# Research: Automation (feature 015)

Phase 0 of the plan. Every decision below was taken from the code as it stands on `015-automation`
at `a11cf893` (cut from `014-drum-sequencer` at `4432a3d4`), read on 2026-12-22, from the contracts
of features 009 to 014 and from the sources named in each section. Library facts: no dependency is
added and no library API is used that the code does not use already (R34). One question arose, the
constant of the keyboard's menu key: Context7 returned nothing on it in the two commands spent
(`library "Compose Multiplatform"`, then `docs /jetbrains/compose-multiplatform`; no quota error),
so R27 leaves the constant to be read from the Compose UI 1.13.0 artifacts when that key is bound.

Paths are relative to `app/` unless they start with `specs/`, `design/` or `docs/`.

## R1. What the code offers, what stands in the way, and the state of feature 014

**Decision**: build on eight existing mechanisms, add four, and write this plan on feature 014's
contracts.

| Need | What exists | Verdict |
|---|---|---|
| A change at an exact place | `TransportClock::frame` is the only position; `TempoMap::beatsToFrame` rounds once; `renderPlaying` cuts a block at clip edges. Every setter takes effect at the start of the next block (up to 4 096 frames) | **Added**: curves are evaluated inside the render, by place (R10) |
| A setting on its way to a value | `GainRamp` (10 ms, linear, per sample) on each side of a strip and on the master; `SettingSmoother` (one pole, 5 ms, stepped every 32 frames by `ControlClock`); 60 ms glides on a delay's time and a reverb's pre-delay | Reused for jumps and for the hand; a moving curve is written past them, because each trails a moving target by more than FR-046's 1 ms (R10) |
| Host to callback without a lock | `TripleBuffer` (by value), atomics (`MixParams`, `EffectParams`), objects the callback holds through a pointer and the host frees two rendered blocks later (clip sources, effects) | Reused: a table by value, curves behind pointers (R9) |
| The travel of a control | `FaderTaper` (core), `SettingLaw` and `EffectSetting` (core); the volume's and the master's steps in `FaderScale` (`:shared:ui`); nothing in the engine, which receives linear gains and settings in their units | **Added**: one descriptor in core (R6) and four laws in the engine (R4) |
| Curves, their measures and their drawing | `core.curve` and `ui.curve` (013): quadratic segments, exact split, `yAt`, `nearest`, `mould`, limits, `CurvePath`, `CurveHandle` | Reused and extended, never built beside (FR-015; R3, R17, R22) |
| A value on show at display rate | `TransportTelemetry` read in draw lambdas; `Fader` takes its value through composition, `Knob` glides to it over 300 ms; no call reads a setting back from the engine | **Added**: a live source the controls read in the draw phase (R19) |
| One gesture, one undo step | `ProjectSession.edit` with `coalesces` and `closeEditGroup`; every drag step is a full `ProjectEdit`; there is no path beside edits | Reused; **added**: the written move, which is not an edit until its pass ends (R16) |
| What an undone step was | `ProjectChange.between`, `EffectsCopy.step` | Extended (R8) |
| An unknown part of a document kept whole | `EffectSerializer` keeps an effect of an unknown type as its raw object | Reused as the pattern, and as the carrier of an unknown effect's curves (R2, R5) |
| A per-project store of what is open | `RackViewStore` (`@SingleIn(AppScope)`, never saved) | Reused as the pattern (R20) |
| A journey with a load phase | `EffectsJourney`, `EffectsLoadProject`, `tracepulse`'s phases | Reused as the pattern (R31) |
| A track's row | One fixed height per layout and one `rowPitch` that turns a vertical clip drag into a count of tracks; `TrackList` has no row after the tracks | Changed: rows of several heights and a Master row (R21) |

**Feature 014.** Its `tasks.md` has 169 open tasks and none done; `app/` holds no pattern clip, no
drum table, no Pads destination; the engine header stands at revision 11. Feature 015 comes after
014 in the constitution's build order and is specified against it. So:

- Implementation starts when 014's code has been merged into this branch (plan, workflow notes).
  Until then nothing of `app/` is touched here.
- Names and numbers that 014 defines are taken from its contracts: engine ABI revision 12 (this
  feature is revision 13), the health struct at 72 bytes (80 here), `Track.drums` before
  `Track.automation`, format version 2 (3 here), 57 sections, 20 counters and 77 catalogue lines
  (65, 22 and 87 here), the repeat's wrap inside a block, `ProjectSession.edit` returning early for
  an edit that changes nothing, `StepHaptics`. The first task after the merge reads them against
  the merged code and corrects this plan's figures where 014's implementation moved.
- Where 014 changes a file this feature changes too (`TrackMenu`, both track headers, `TrackLane`'s
  canvas, the toolbar's overflow menu, `TimelineViewModel`'s selection, the shortcut catalogue),
  this feature's change is made on 014's form of it.

**Rationale**: the spec already rests on 014 "as specified" (its Assumptions); planning on the
contracts keeps the two features' numbers from colliding, and the dependency is stated where the
first task will meet it.

**Alternatives**: planning on revision 11 and re-planning after 014 (the same ABI revision, format
version and catalogue lines would be claimed twice); waiting for 014's code before planning (the
owner asked for this plan now, in a worktree that leaves 014 alone).

## R2. Where a curve lives in the document

**Decision**: a curve lives inside what it belongs to.

- A track's volume and pan curves: `Track.automation: TrackAutomation? = null`, appended after
  `drums`.
- The master volume's curve: `Project.masterAutomation: MasterAutomation? = null`, appended after
  `masterEffects`.
- An effect's curves: `Effect.automation: EffectAutomation`, inside the effect's own object,
  written by `EffectSerializer` only when it holds something.

Each holder is written as one JSON array, `"automation"` (`"masterAutomation"` on the project), of
curve objects that name their setting: `{ "setting": "volume", "on": true, "points": [ … ] }`; an
equaliser's settings add `"band"`. A holder that is empty is `null` (the editor keeps that), and a
`null` is not written (`explicitNulls = false`), so a project without automation encodes byte for
byte as before.

**Rationale**: FR-061 asks that a curve live with what it belongs to. Inside the effect, removing
the effect removes its curves and Undo brings them back, a move within the rack keeps them, a
preset (which replaces `settings`) leaves them, and a copy of the project (which keeps effect ids)
carries them, all without a line of code. An effect of an unknown type is already kept as its whole
raw object (`UnknownEffectSettings.raw`), so its curves are kept too. The serializer of an effect
knows the effect's type, which is what decides whether a curve's setting is known (R5). FR-060's
wording, "an effect by its stable identifier with the setting's name", is met by the object that
carries both.

**Alternatives**: one list on the track keyed by effect id and setting (every rack edit would have
to tidy it, an orphan needs a rule and a validation failure, and the curve's serializer cannot know
the effect's type); a top-level list keyed by track id (breaks on the copy of a project, which
gives tracks new ids); a holder that is always present and written (changes every existing document
and both golden files). The cost of the nullable field is in Complexity Tracking 5.

## R3. A stretch is one quadratic segment, and its bend is that segment's control point

**Decision**: the stretch between two points is one quadratic Bézier segment in the plane of place
and travel. Its bend is the control point, given in the stretch's own unit square: `Bend(x, y)`,
both in 0…1; `(0.5, 0.5)` is straight and is stored as no bend at all. For a fraction `p` of the
stretch's length in beats:

```text
t = p / (x + sqrt(x² + (1 − 2x)·p))        (t = 0 for p = 0)
s = 2·(1 − t)·t·y + t²
```

`s` is the fraction of the way from the first point's travel to the second's. With `x` and `y` in
0…1 both coordinates rise with `t`, so a stretch stays between its two values and never turns back
(FR-027). The toolkit gains `core.curve.Bend` with `at(p)`, `split(p)` and `moulded(height)`
(contracts/curve-toolkit-additions.md):

- **Split** at `p` (de Casteljau at `t`): the left part's bend is `(t·x / p, t·y / s)`, the right
  part's `(((1 − t)·x + t − p) / (1 − p), ((1 − t)·y + t − s) / (1 − s))`; a part without length or
  without height is straight. Both are again bends in 0…1, so the family is closed: a point added
  on a bent stretch (FR-019) and a pass that cuts through one (FR-034) leave both parts sounding
  exactly as before.
- **The bend handle** stands on the curve at the middle of the stretch's length. Dragging it to the
  height `m` moves `y` alone: `y = (m − t₀²) / (2·(1 − t₀)·t₀)`, held in 0…1, with `t₀` the `t` of
  `p = 0.5` (the toolkit's `mould` for a quadratic, with the place held). On a stretch that was
  never split (`x = 0.5`, `t₀ = 0.5`) the handle travels from a quarter to three quarters of the
  stretch's height: `s = p²` at one end (a slow start), `s = 2p − p²` at the other.
- A double tap stores no bend (straight).

**Rationale**: one shape with one handle is what FR-027 asks for, and the quadratic is the smallest
family that is closed under splitting; a power law or a one-number family is not, and the remaining
parts of a cut stretch could then only be approximated. The lane draws the same segment with
`MutableCurve.quadTo` (the map from beats and travel to pixels is affine, so the drawn curve is the
evaluated one), and the engine evaluates the same closed form with one square root. The form above
divides by a sum of positive terms, so it has no cancellation near `x = 0.5`.

**Alternatives**: a symmetric one-number bend along the diagonal (a stronger bend, but a split part
falls outside the family); cubic segments (two handles, and no closed form for the place); the
toolkit's `Curve.yAt` in the engine (24 bisection steps where one root does); storing a cut stretch
as extra points on the old curve (the curve would change shape slightly at every pass).

## R4. The value of a curve at a place: one definition, held three times by fixtures

**Decision**: for a curve with points `(bᵢ, vᵢ)` in order of place, the setting's scale (R6) and a
place `b`:

1. Before the first point the value is `v₀`; at or after the last, the last point's.
2. Otherwise `i` is the last point with `bᵢ ≤ b`. At `b = bᵢ` the value is `vᵢ` itself. Two points
   at one place are a sudden change, and the later one counts from that place on.
3. Inside the stretch, `p = (b − bᵢ) / (bᵢ₊₁ − bᵢ)`, `s` by R3 with the stretch's bend, `u = uᵢ +
   (uᵢ₊₁ − uᵢ)·s` with `u = travelOf(v)`, and the value is `valueAt(u)`.

A value at rest (at a point, before the first, after the last, on a stretch between equal values)
is the stored number, never one that went through the travel and back, so a band resting at 0 dB
still leaves its equaliser's path bit for bit as 013 defines.

The definition exists in Kotlin (`AutomationCurve.valueAt` on `core.curve.Bend`), in C++
(`automation/curve_eval`) and in Python (`tools/automation_oracle.py`).
`tools/make-automation-fixtures.py` writes `engine/tests/fixtures/automation_fixtures.h` and
`shared/core/src/commonTest/kotlin/audio/tembra/core/automation/AutomationFixtures.kt` from the
oracle; `--check` fails when either is stale, and the tools' unit tests, which CI runs, run that
check (the pattern of 013's effect fixtures). The engine needs four laws for the travel: linear,
logarithmic and cubic ratio over a range (013's `SettingLaw`), and the fader's taper (012's knots,
then `10^(dB/20)`).

**Rationale**: FR-045 asks that a straight stretch sound as the control moved at an even speed,
which is interpolation in travel; SC-003 asks that what is drawn be heard. The engine cannot take a
curve already mapped to its unit without either a dense table or an error that grows with the bend.
Fixtures hold three small formulas to one oracle, as 013's hold the effects.

**Alternatives**: Kotlin flattens every curve into straight pieces in the engine's unit (a bent
frequency sweep needs dozens of pieces per stretch; a curve of 4 000 points would be rebuilt and
copied on every frame of a drag); interpolation in the unit (a volume fade would not sound even,
and a frequency sweep would rush through the low octaves); the engine's result read back for the
display (R19).

## R5. The format version follows the content, and unknown curves are kept

**Decision**: `ProjectDocument.CURRENT_VERSION` becomes 3. `versionOf(project)` is 3 when any
holder of R2 holds anything, else 2 when a track has `drums`, else 1. A version 2 document is read
through an identity step 2 → 3. A curve whose setting this version does not know is kept as its raw
JSON object and written back unchanged; it is not listed and plays nothing (FR-060):

| Where | Known settings | Anything else |
|---|---|---|
| `TrackAutomation` | `"volume"`, `"pan"` | kept raw |
| `MasterAutomation` | `"volume"` | kept raw |
| `EffectAutomation` | the keys of the effect type's knob settings (`EffectSettings.settingsOf(type)`), with `"band"` 0…3 for an equaliser | kept raw |
| An effect of an unknown type | none: the whole effect is raw already | |

A curve object that names a known setting but cannot be read (a point without a place, a value that
is not a number) makes the document `Malformed`, as any broken field does.

**Rationale**: a build from before this feature ignores unknown keys, so it would open a version 1
or 2 document with curves, play the song without its fades and lose them at the next save. Refusing
the document (`DocumentTooNew`) is what 014 chose for drums for the same reason, and FR-060 points
at 009 FR-046. Keeping unknown curves raw lets a later version automate more settings (switches,
FR-065) without a new version number. The kept objects count as content for `versionOf`, since only
a later version can have written them.

**Alternatives**: version 2 for both (a 014-only build would drop the curves silently); every curve
typed with a free-text setting name (keys a later version adds inside a point would be lost on
save, which is what "written back unchanged" forbids); a validation failure for an unknown setting
(a later version's project would not open at all).

## R6. One address for a setting and one scale for its travel

**Decision**: in `core.automation`:

- `AutomationTarget`, a sealed address: `TrackVolume(track)`, `TrackPan(track)`, `MasterVolume`,
  `EffectKnob(rack: RackTarget, effect: EffectId, key: SettingKey)`. `SettingKey(name, band)` is an
  effect setting's name in the document (013's `EffectSetting.id`) with its equaliser band. The
  master's pan cannot be written down.
- `SettingScale`, what a lane, a step, a readout and the evaluator need of a setting: `range`,
  `default`, `travelOf`, `valueAt`, `step`, `page`, `format`, `words`, `settlesOnDefault`, and the
  law of its travel with its range. Four implementations: `VolumeScale` (`FaderTaper`; −∞…+6 dB;
  0.5 and 6 dB; settles), `PanScale` (linear, −100…100, left at travel 0; 1 and 10; settles),
  `MasterVolumeScale` (linear, 0…100 %; 1 and 10; default 80) and `EffectSettingScale`, which wraps
  013's `EffectSetting` (an equaliser band's gain settles). The steps of `VolumeScale` and
  `MasterVolumeScale` move from `FaderScale` in `:shared:ui`, which then reads them from core.
- `Project.automation(target): AutomationCurve?`, `Project.scale(target): SettingScale?` (null for
  a setting that does not resolve) and `Project.plain(target): Float?`, the setting's stored value.

Curve values are `Float` in the control's own unit: decibels, pan and master percent (which the
plain settings hold as whole numbers), and an effect setting's unit.

**Rationale**: the spec's "automatable setting" has a range, a travel, a unit, a default and a step
"all defined by the earlier features" (Key Entities); those definitions are in three places today,
one of them in the UI module where core cannot reach it. A sealed address makes the editor's `when`
exhaustive and an impossible address unwritable.

**Alternatives**: a registry keyed by strings (an `else` branch in every reader); volume and pan
added to `EffectSetting` (it reads and writes `EffectSettings`); the travel left in `:shared:ui`
(the editor's split and the recorder's thinning work in travel and are core).

## R7. Seven new edits, and five existing ones that hand the setting over

**Decision**: new `ProjectEdit` types, one data class per file in `core.project`, each naming its
`target`:

| Edit | Does | Refused when |
|---|---|---|
| `AddAutomationPoint(target, beats)` | A point on the line at `beats`, with the line's value there; a bent stretch is split by R3. The first point makes the curve, on, at the setting's stored value | The setting does not resolve; the curve holds 4 000 points; two points share that place |
| `MoveAutomationPoints(target, first, points)` | Replaces the points from `first` on with as many given ones (their places, values and bends): a drag of one point or of a selection, a run of steps, a settle on the default | A value outside the range; a place before the earlier neighbour or after the later; a third point at one place |
| `RemoveAutomationPoints(target, first, count, at)` | Removes them; the stretch that closes the gap is straight. Without points the curve is gone, and if it was on the setting takes the value it had at `at` | The range is not in the curve |
| `SetAutomationBend(target, index, bend)` | The bend of the stretch after point `index`; `null` is straight | No such stretch; a bend outside 0…1 |
| `SetAutomationOn(target, on, at)` | The switch. Going off, the setting takes the curve's value at `at` | No curve |
| `ClearAutomation(target, at)` | Removes the curve; if it was on the setting takes the curve's value at `at` | No curve |
| `RecordAutomation(writes)` | One pass: for every `AutomationWrite(target, from, to, points)` the curve from `from` to `to` is replaced by `points` (`AutomationSplice`: the old curve's value just before `from` stays as a point, the old stretch that `to` cuts keeps its shape), a setting without a curve gains one that holds its stored value before `from`, and the curve is on | A write for a setting that does not resolve; points out of order or outside the write |

`at` is the playhead's place at that moment, which the session supplies: the editor reads the curve
there and stores the value as the setting's own (FR-025, FR-042, FR-044), so it stays a pure
function and no caller can hand it a wrong value. A selection is a run of neighbouring points (a
tap selects one, a marked stretch and "Select all" a run), so `first` and a count name it.

Existing edits that set a value by hand hand the setting over (FR-041): `SetGain`, `SetPan` and
`SetMasterVolume` switch that setting's curve off when it is on; `AdjustEffect` and
`SetEffectSettings` gain `moved: PersistentSet<SettingKey>`, the settings the change was made on,
and switch those settings' curves off. The value and the switch change in one result, so they are
one undo step.

**Rationale**: every one is a pure function from state to state (Principle V). The moved points are
given whole instead of as a difference because the session replaces the last snapshot during a drag
(`coalesces`): an edit that says where the points are gives the same result however many steps came
before. `moved` has to be told and cannot be found by comparing: a double tap that returns a knob
to its default while the stored value already is the default changes nothing in the settings, yet
it must take the setting from its curve (the control showed the curve's value). The caller knows
what the hand touched and what it changed: a knob its setting, an equaliser's handle those of its
two that the drag changed, a preset the settings whose value on show differs from the preset's.

**Alternatives**: points with identifiers (longer documents; nothing else needs them); a move given
as a difference (accumulates over a coalesced run); one wrapper edit "by hand" around any other
(two types for every change); the session issuing the change and the switch as two edits (two undo
steps, against FR-041).

## R8. Undo steps and their names

**Decision**: `coalesces` gains: `MoveAutomationPoints` after one with the same target, `first` and
count; `SetAutomationBend` after one with the same target and index. Every other new edit is a step
of its own. A drag ends with `closeEditGroup()`, a run of steps 500 ms after the last, as today.
`ProjectChange` gains `AutomationChanged(target, what)` with `what` one of `Points`,
`Switched(on)`, `Cleared`; `between` looks for it first, before the racks, so a step that changed a
value and a switch together is named by its automation. `AutomationCopy.step` words it: "Volume
automation, Track 1".

**Rationale**: FR-030 lists the steps; the list is the coalescing rule read backwards. The
session's take lock is the ViewModels' (undo and redo are refused while a take runs), and R30 adds
this feature's rows to it.

**Alternatives**: a begin and commit pair around a drag (the session has none, and every other
gesture works without); naming a hand-over by its value ("Volume") and leaving the switch unsaid.

## R9. How curves reach the callback: one immutable object per curve, one table by value

**Decision**: engine ABI revision 13 adds three functions (contract `engine-c-abi-v13.md`):

```c
int32_t tembra_automation_set(const tembra_automation_curve* curve,
                              const tembra_automation_point* points);
int32_t tembra_automation_replace(const tembra_automation_curve* curves, uint32_t count,
                                  const tembra_automation_point* points,
                                  uint32_t with_next_arrangement);
void    tembra_automation_read(tembra_automation_state* out);
```

- The host (any thread but the callback, under a host mutex the callback never takes) builds one
  immutable `AutomationCurve` object per curve, allocated there, and keeps a table of up to 6 400
  entries of 16 bytes (the track's index or 64 for the master, the kind, an effect's handle and
  parameter index, the pointer), sorted by target. It publishes the table by value through a
  `TripleBuffer` (about 102 KB a copy, as 014's drum table is 52 KB).
- The callback takes the newest table in the block prologue. A table published with
  `with_next_arrangement` is stamped with the next arrangement's serial and applied in the block
  that takes that arrangement, by 014's renderer rule 1, so a moved or deleted track never meets a
  curve at its old index.
- A curve object that left the table is freed by the host two rendered blocks after the table
  without it was published, as clip sources are.
- An entry whose effect handle is stale (its slot's generation moved on) is skipped, as a late
  setter is today.
- The engine knows only curves that play. A curve that is off, unresolved, of a setting its effect
  is not using, or under the hand that writes it is simply not in the table (R15), and the setting
  is then its plain parameter.

6 400 covers a curve on every setting FR-052 allows: 64 tracks with volume, pan and eight
equalisers of twelve knob settings (98 each), and the master (97), 6 369 together.

**Rationale**: `set` sends one curve, so a drag copies one curve's points per frame (96 KB at the
limit of 4 000) and one table; `replace` sends all when the tracks or the racks change. A table by
value keeps the callback from ever following a pointer the host is rewriting; the objects behind it
are immutable. Nothing is allocated, freed or locked on the callback (Principle I).

**Alternatives**: everything in one fixed table (4 000 points for each of 6 400 curves is 600 MB);
a command per point through a fifo (an edit of a hundred points is a hundred commands, and undo is
a rebuild anyway); one object for all curves rebuilt per edit (a drag in a large project would
rebuild megabytes per frame); curves keyed by track identity in the engine (it has indices only,
and 014's serial already pairs a table with its arrangement).

## R10. Applying a curve: the exact value at every control step, and a correction that falls to zero

**Decision**: a setting that follows a curve is written as `exact(place) + correction`.

- **The step.** While a curve moves, its consumer takes a value every 32 frames (0.67 ms at 48 kHz)
  and moves in a straight line to it: the value is the curve's at the *end* of the step, so the
  consumer passes the exact value at every step boundary and is never behind.
- **A track's strip and the master.** `GainRamp` gains `rampTo(target, frames)`. A strip with a
  moving volume or pan curve is stepped on the transport's own 32-frame grid: each step computes
  the fader gain and the pan from their curves (or their plain values), the side gains by the pan
  law, times audibility, and ramps both sides to them. A sudden change inside a step ends the step
  at its frame, so it begins on its sample. The pan law's sine and cosine run once a step, and only
  while the pan moves.
- **An effect's settings.** `Effect` gains a feed: at each of its own control ticks (013's
  `ControlClock`, every 32 frames) a fed setting takes `exact(tick + 32 frames) + correction` as
  its smoother's value, where a setting by hand steps its smoother towards its target. The five
  effects' `stepControls` change by one call per smoother; without a feed they run exactly as
  before.
- **The correction.** At a discontinuity (a sudden change in the curve, a jump of the playhead
  while the track sounds, a table that changes this curve or adds it, a change of the plain value
  or of audibility beside it) the correction is set to what the setting is at that moment minus
  what the curve now says, and falls to zero in a straight line over 10 ms. A sudden change
  therefore begins within one step of its place and is complete in 10 ms (FR-046, FR-047), and a
  ramp that follows it is followed exactly from then on.
- **The glides.** A delay's time and a reverb's pre-delay keep 013's 60 ms glide: the fed value is
  the glide's target. FR-047 names this exception, and R35 notes how it meets FR-048.
- **No curve moving, no work.** For each segment the callback asks each curve once whether its
  value changes inside it. If not, the value is a target like the hand's (set only when it differs
  from the last one), the strip is not stepped and the effect is not fed: a flat curve costs one
  comparison a segment (FR-052).

**Rationale**: the existing smoothers cannot be driven by a moving target: a one pole of 5 ms
trails a ramp by about 5 ms and a restarted 10 ms ramp trails too, against FR-046's 1 ms. Writing
the exact value and smoothing only the discontinuities meets both requirements with one rule for
strips, master and effects, and it reuses what the effects already do inside a control period (they
move in a straight line from the last value to the new one). The correction is the hand's own
smoothing (10 ms, as `GainRamp`), so a jump sounds as a control moved by hand does.

**Amended while implementing (T131, 2026-12-28)**: for an effect's parameter the hand's own
smoothing is not a line of 10 ms but the parameter's `SettingSmoother` (one pole, 5 ms, along the
quantity the parameter is smoothed in). T126's test of a sudden change across the whole range of
every knob found the 10 ms line in the parameter's unit stepping harder than the same change by
hand on 22 of the 30 knobs (up to seventeen times: a level in dB rising in a straight line makes
its largest steps at the top, where the smoother has almost arrived). An effect's correction now
falls as its smoother's way does (`SettingSmoother::follow`), so a curve's sudden change is the
hand's, tick for tick; a strip's and the master's stay the 10 ms line, which is their hand's.
contracts/engine-c-abi-v13.md rules 9 and 10 say it as built.

**Alternatives**: targets sent to the smoothers from a look-ahead place (exact only on a steady
ramp, early at every corner, and a sudden change would start early by the look-ahead); the whole
graph rendered in 32-frame pieces (fifteen times the per-call work of every track for a 480-frame
block); a per-sample evaluation (a power and a root per sample per curve, for nothing the step does
not give); snapping without a correction (a click at every discontinuity).

## R11. Chase, stopped playback, the repeat, the tempo, and what does not sound

**Decision**:

- **By place, not by history.** A curve's value depends on the place alone, so there is nothing to
  chase: the first segment after a start, a seek or a wrap of 014's repeat evaluates at its own
  place (FR-048). A follower that was not sounding (a track without a clip, an effect behind its
  idle gate or switched off) takes the exact value at once; one that was sounding takes it through
  the correction, so nothing clicks and nothing glides from the old place's value.
- **Stopped.** While the transport is stopped the callback holds every curve at the playhead's
  place: the monitored input and 014's pad taps sound through the values the controls show
  (FR-040). A stopped place is a flat curve, so this costs a comparison a block.
- **The pause tail** (5 ms past the kept position) is rendered with the values of its own frames.
  **A count-in** before the first point reads the first point's value, as any place before it does.
- **The tempo.** Points are kept in beats and a step's place is `frame / framesPerBeat` at the
  moment it is rendered, so a tempo change moves every point with its beat and nothing is
  recomputed (FR-049; the clock already keeps the beat position at a tempo change).
- **Muted, switched off, idle.** Nothing has to "keep running" (FR-050): when the sound returns,
  the value is the curve's at that place.
- **A project without automation** renders bit for bit as before: every new path is behind "this
  consumer has an entry".

**Rationale**: evaluation by place removes the state that chasing needs. The same rule serves the
seek while playing, where racks ring on and the 10 ms correction is "the smoothing of FR-047".

**Alternatives**: automation running only while playing (a control would show the curve's value
while the monitored input sounds through the plain one); snapping at every jump (a click under a
ringing reverb).

## R12. No alignment for the latency of effects

**Decision**: none is added. Only the distortion delays its track, by 11 frames (0.23 ms) for its
oversampler; no rack reports a latency and the tracks are not aligned to one another today. A curve
on a setting behind a distortion is early against that track's sound by those 11 frames, inside
FR-046's 1 ms; the engine's place test covers the case.

**Rationale**: the spec's assumption ("a rack within a millisecond", 013 SC-006) holds in the code.

**Alternatives**: delaying each curve by its rack's latency (a per-rack sum that nothing else needs
yet; it belongs to the feature that first aligns tracks).

## R13. Two counters; the health struct grows to 80 bytes

**Decision**: `tembra_audio_health` grows from 72 bytes (revision 12) to 80: `automation_late` at
offset 72, `automation_curves_max` at offset 76. `automation_late` counts sudden changes of
sounding settings whose first written value came more than 48 frames (1 ms) after their place; by
R10 the step bounds that at 32, so it is zero by construction and the counter proves it on devices.
`automation_curves_max` is the largest number of entries in a table the callback applied since the
transport opened. `tembra_automation_state` (16 bytes, a seqlock) reports the tables published and
applied and the curves in the applied one, for the session's acknowledgement in measurement builds
(R31).

**Rationale**: the spec declares both counters; a count of late changes that is structurally zero
is still the proof on a device, as 014's `late_hits` is.

**Alternatives**: no late counter (the spec asks for it); counting every step that was late by any
amount (a step is never late, it is the unit).

## R14. The Kotlin seam

**Decision**: `AutomationAudio` in `audio.tembra.engine`, joined into `AudioEngine`:
`setAutomation(curve: EngineCurve)`, `setAutomationTable(curves: List<EngineCurve>,
withNextArrangement: Boolean)`, `readAutomation(into: AutomationSnapshot)`. `EngineCurve` holds the
track index, the kind, the effect's handle and parameter index, the law with its range and a packed
`EnginePoints` (places as `Double`, value, travel and the bend as `Float`). The Android actual
packs into a direct `ByteBuffer` it reuses (`ArrangementBuffer`'s pattern), the iOS actual into
pinned arrays; `FakeAudioEngine` records the calls and serves a scripted snapshot.

**Rationale**: the seam carries what the engine speaks (indices, handles, travel), because only the
session knows a track's index and an effect's handle; the mapping from the document is a pure
function beside it (R15). No `expect`/`actual` is added.

**Alternatives**: the seam taking core's curves (it would need the session's handle table); a call
per point.

## R15. The session keeps the engine in step

**Decision**: `AutomationEngineSync` in `ui.session`, beside `EffectsEngineSync` (whose handles it
reads), with `AutomationMapper`, a pure function from a project and the handles to the curves that
play:

- A curve plays when it is on, its setting resolves, its effect is using the setting
  (`EffectSetting.usedBy(settings)`: not a band's gain while the band is a cut, not a delay's free
  time while "Sync" is on; FR-050) and no hand is writing it (R16).
- After a new edit of R7, an existing edit that switched a curve off, or a grip: `setAutomation`
  for each curve whose object changed (the document's lists are persistent, so an unchanged curve
  is the same object).
- After an edit that changes the tracks or a rack, on opening the transport, and on undo and redo:
  `setAutomationTable` with every playing curve, with `withNextArrangement` when an arrangement was
  published in the same step.

**Rationale**: the engine holds a derived view and is never the authority (Principle V); the
smallest update per edit is what the session already does for gains and racks.

**Alternatives**: the whole table after every edit (megabytes per frame in a large project); the
engine told about switches and unused settings (rules that live in Kotlin today).

## R16. Recording the moves of a control

**Decision**: `AutomationRecorder` in `ui.session`, owned by the session, so that a pass outlives
the screen it began on.

- **Arming** is view state (R20). The recorder writes a setting while it is armed and the project
  plays.
- **The grip.** Every control of FR-008 reports when a finger or a pointer is on it (a watch in the
  initial pointer pass that consumes nothing, as `KnobField`'s hold watch). On a grip of an armed
  setting during playback the recorder takes the curve out of the engine's table (the setting is
  then its plain parameter, which the control drives) and begins a stretch at that place with the
  value the control shows. Keys and the wheel have no grip: their stretch begins with the first
  step and ends with the 500 ms that end a run today.
- **A move** of a gripped setting does not become an edit. `ProjectSession.edit` hands `SetGain`,
  `SetPan`, `SetMasterVolume` and the `moved` settings of an `AdjustEffect` to the recorder first:
  a written setting's value goes to the engine by the call the edit would have made (so the sound
  follows the hand exactly as without automation, FR-032) and into the stretch's samples; whatever
  else the edit changes goes on as an edit.
- **The place of a move** is the place the engine is rendering when it takes the value: the last
  block's frame plus the time since that block (`TransportSnapshot.positionFrames`,
  `blockTimeNanos`), through the tempo map. That is where the change sounds, in this pass and in
  every later one (FR-032 "at the places at which the moves were heard"); it is exact to one block.
- **The release.** The stretch's samples are thinned (R17). Where the old curve has points after
  the release, the stretch ends a sixteenth note later on the old curve's value there (FR-033),
  else at the release. The recorder then publishes the *working curve* (the old curve with every
  stretch of this pass spliced in, by the editor's own splice) to the engine, and the setting
  follows it from the released value on, without a jump.
- **A jump** of the playhead during a grip (a seek, which the session makes itself, or a wrap of
  the repeat, whose span the session set) ends the stretch at the place playback left; the held
  control begins a new one at the new place (FR-037). While a grip is held and the project plays,
  one watch reads the transport every 16 ms to see a wrap; it runs for no other reason.
- **The end of the pass.** When playback pauses, stops or ends, the recorder ends open stretches,
  issues one `RecordAutomation` with every write (one undo step, FR-036), disarms the written
  settings and posts the notice of R29. A count-in disarms everything (FR-038).

**Rationale**: FR-036 makes a pass one undo step and FR-041 exempts a setting "being written" from
the hand-over, so the moves cannot be edits while they are made. The working curve makes the return
heard in the pass that wrote it. The grip is needed because a held, unmoved control writes too
(FR-032: from the touch to the release).

**Alternatives**: edits during the pass, merged afterwards (the history would hold the pass in
steps, and each move would switch the curve off); recording in the engine and reading the points
back (a fifo and a second copy of the curve logic for a bound, one block, that SC-004's 20 ms
already allows); the audible place for a move (it is where the listener was when the finger moved,
not where the change sounded).

## R17. Thinning, as an ability of the toolkit

**Decision**: `core.curve.ThinPoints.within(xs, ys, count, tolerance, keep)`: Ramer, Douglas and
Peucker's reduction with the distance measured along the value's axis, so the straight line between
two kept points never leaves a dropped sample by more than the tolerance. The recorder calls it per
stretch, in beats and travel, with a tolerance of 0.009 (SC-004's 1 % with a margin), and keeps
straight stretches only. Then, for any bar of the stretch that keeps more than sixteen points, it
doubles the tolerance for that bar until sixteen remain. A curve that a pass would take past 4 000
points is thinned the same way until it fits; when the points outside the written stretches already
fill the curve, the setting is left unwritten and the limit's message says so.

**Rationale**: the kept points are recorded samples, so none is early or late; the value's error is
bounded by the tolerance by construction; a sweep that is steady to within 1 % of the travel is two
points, and a smooth one needs seven straight pieces only when it bulges by half the travel. The
cap is SC-004's own bound.

**Alternatives**: fitting bends (fewer points on smooth sweeps, a fit to verify, and a curve that
no longer passes through what was played); a fixed rate of points (many where nothing happens, too
few in a quick move); thinning the whole pass at its end (a long pass would cost several
milliseconds on the main thread at the pause; per stretch it is spread over the releases).

## R18. Places, Snap and neighbours

**Decision**: `core.automation.PointPlacement`, pure: from a wanted place, the two neighbours, the
grid and a smallest gap it returns where the point rests: on the nearest grid line or on a
neighbour's place when that is nearer (FR-018), never past a neighbour (FR-026), and one gap short
of a place that two points already share. The gap is the grid step with Snap on and the beats of 4
dp at the present zoom with Snap off. A value released within 2 % of the travel of the default
rests on the default for the scales that settle (FR-022).

**Rationale**: `Snap.snap` knows nothing of neighbours; the rule is needed by the drag, the steps,
"Earlier" and "Later" and the keys alike, so it is one function with a table of cases to test.

**Alternatives**: the rule inside the editor (the editor would need the grid and the zoom, which
are view state).

## R19. Values on show at display rate: Kotlin evaluates the curve at the audible place

**Decision**: nothing is read back from the engine. `AutomationTelemetry` in `ui.session` gives,
for a target, a `LiveValue` (`fun interface LiveValue { fun read(frameNanos: Long): Float }`) that
evaluates the document's curve (or the recorder's working curve) at the audible place of
`TransportTelemetry`, once a frame for all readers. It is null for a setting that follows no curve.

- `Fader`, `Knob` (and so `PanKnob`), `GainSlider`, `PanSlider`, `MasterVolumeSlider`,
  `GainReadout` and the lane header's value gain an optional `live` source. With one, the control
  draws its handle and its readout from `live.read` in the draw phase while the project plays,
  begins a drag at that value and compares a new value against it; `Knob` already has
  `followsAtOnce` to skip its glide.
- The value the control takes through composition is the curve's at the session's polled position
  (10 times a second, as `pollPosition` is today): it serves the semantics, the stopped state and
  the tests. A screen reader therefore reads the present value on focus and announces nothing by
  itself (FR-040).
- A readout is drawn text whose string is made again only when the value's last shown digit
  changes.
- An effect's plot takes a `LiveSettings` source and rebuilds its frame in the draw phase from the
  stored settings with the followed values laid over them, with `snapTo` (what moves with a curve
  is never eased, as what is dragged).

**Rationale**: the document is the authority and Kotlin holds the same definition the engine does
(R4), so a second value path through the ABI would only add a way to disagree. The playhead is
drawn from the same audible place, so a control is as close to the sound as the playhead is
(FR-040's 50 ms). Reading in the draw phase is Principle II's telemetry rule.

**Alternatives**: applied values published by the engine once a block (new ABI, values of the
block's start, eight watch slots today); a `StateFlow` of values at display rate (the recomposition
storm Principle II forbids); the 10 Hz value alone (a fader would move in steps, 100 ms behind).

## R20. View state: one store for lanes, selection and arming

**Decision**: `AutomationViewStore` in `ui.automation`, `@SingleIn(AppScope)`, keyed by project,
never saved: the open lanes in the order they were opened, the setting each owner shows and showed
last, the selection (a run of points of one lane), the armed settings, and a request to show a
setting (state with an acknowledgement). Nothing of it goes to `view.json` (FR-062: a project opens
with every lane closed). `AutomationController`, a plain class as `RackController` is, holds the
commands (open, close, show, add, select, move, step, bend, delete, clear, switch, arm) for
whichever ViewModel is in front: `TimelineViewModel`, the track settings' and the master effects'
controllers, the mixer window's.

The store applies FR-005: where the window is narrower than 600 dp or shorter than 480 dp, opening
a lane closes the others, and a window that shrinks keeps the lane opened last.

**Rationale**: a knob on the track settings screen arms a setting and shows its lane on Timeline,
and the mixer window marks what Timeline armed: the state belongs to no one screen. `RackViewStore`
is the same answer to the same question.

**Alternatives**: the state in `TimelineViewModel` (the other screens could not read it); in the
session (it is not about the project or the engine); in `view.json` (FR-062 forbids it).

## R21. Rows of several heights, and the Master row

**Decision**: `core.timeline.RowGeometry`, pure: from the rows' kinds (a track, a track with an
open lane, the Master row) and the layout it gives each row's top and height and the row at a
height. `TrackRow` takes its height from it; the vertical clip drag asks it for the row under the
finger where it divided by one `rowPitch`. The Master row is one more item of `TrackList`'s lazy
column after the tracks, keyed apart from them; the drop target, which reads a row's key as a
track, passes it over.

| Layout | Closed row | Row with an open lane |
|---|---|---|
| Expanded (at least 840 dp wide and 480 dp tall) | 96 dp, as today | 272 dp: in the header column the track's own header (96), the setting's name and value (44), the lane's controls (44) and the point bar in two rows (88); the lane is as tall |
| Narrower, at least 480 dp tall | header strip 56 dp and lane 88 dp, as today | header strip 56 dp, lane header strip 48 dp, lane 168 dp |
| Shorter than 480 dp | as today | the lane header strip (48 dp, with the track's colour and name first) in place of the track's strip, lane 112 dp |

In the header column the point bar is always in place and unavailable without a selection, so a
row's height never changes when a point is selected. Five buttons of 44 dp do not fit the column's
200 dp in one row, hence two.

**Rationale**: FR-053's heights; the lane's height is its control's travel (FR-013), so a tall lane
on a tablet is a finer control, not waste. A pure geometry is testable on the JVM and is the one
place the heights are added up.

**Alternatives**: the point bar taking the controls' place in the column too (FR-024 puts it under
them); a wider header column (009 FR-055's width is an existing design, not this feature's to
change); a row that grows when a point is selected (the lane would jump under the finger).

## R22. The lane: one draw node, one pointer handler, a node per visible point

**Decision**: `AutomationLane` is one `Canvas` with one pointer handler, laid over the track's
`TrackLane` in the same box. `TrackLane` gains `dimmed`: its clips are drawn through a layer at 35
% (the alpha a drag's ghost uses) and get no nodes of their own, which is FR-017's "not editable".

- **Drawing** goes through the toolkit: the visible part of the curve is built into a reused
  `MutableCurve` in pixels (`lineTo` for flat and straight parts, `quadTo` for bends) and written
  with `CurvePath`; the tint is the same path closed to the foot or to the default's line; points
  are drawn in one call at their rest size (8 dp), the selected and the hovered ones by
  `drawCurveHandle`, which is `CurveHandle`'s own drawing moved into a `DrawScope` function of
  `ui.curve` that both use.
- **Measuring** goes through the toolkit: `Curve.nearest` for the line under a touch (22 dp), the
  points' own places for reach, `Bend` for the value at a place and for the handle's place.
- **What moves at display rate** (the header's value, the curve that grows during a pass, the grey
  part it replaces) is drawn from `LiveValue` and from the recorder's stretch in the draw phase.
- **Semantics**: the lane is a group with its name and "Add point at playhead"; a visible point has
  a node of its own (adjustable, with FR-058's four actions) when it stands at least 12 dp after
  the last point that has one, and the point the keyboard is on always has one. Complexity Tracking
  2 says why.

**Rationale**: a curve may hold 4 000 points and a composable for each cannot be laid out per
scroll frame; `CurveHandle` also claims every drag that starts on it, where FR-021 lets only a
selected point answer a drag. The clips' lane already is one canvas with nodes for what is visible,
and 014's step field is the same form.

**Alternatives**: a `CurveHandle` per point; a second canvas for the points (two passes over the
same geometry); the lane drawn inside `TrackLane`'s canvas (one composable with two jobs and two
sets of gestures).

## R23. Gestures in a lane

**Decision**: the handler follows `viewportGestures`' protocol (a child claims a gesture by
consuming before the slop; what it leaves scrolls or zooms the timeline):

| Start | Touch | Pointer |
|---|---|---|
| On a selected point or a bend handle | claims at once: the drag moves it | the same |
| On a point that is not selected | a tap selects; a drag is left to the timeline; held still, it selects and then moves (`awaitLongPressOrCancellation`, as a clip lifts) | a press and a drag moves it at once; a double click removes it |
| On the line, away from a point | a tap adds a point and selects it | a click adds; a press and a drag adds and moves |
| Elsewhere in the lane | a tap clears the selection; a drag is left to the timeline; held still, then a drag sideways, marks a stretch | a press and a drag marks a stretch |
| Two fingers, wheel, trackpad | left to the timeline | left to the timeline |

A drag uses `dragByPointer` (the element moves under the pointer; the foundation's `drag` loses it
on iOS), scrolls the timeline near an edge as a clip's does, and is cancelled by Escape with the
points put back. Each move is a `MoveAutomationPoints` computed from the curve as it was at the
touch, so the sound follows (FR-029) and the run is one step.

**Rationale**: FR-021's rule (only a selected point, a bend handle and a held touch answer a drag)
is exactly "consume or leave"; SC-002's thousand gestures test it.

**Alternatives**: a separate edit mode for lanes (a mode is what the spec avoids); a lock button.

## R24. The lane's header, the point bar and the list

**Decision**: `LaneHeader` holds, in FR-011's order, the setting button (name and live value), the
automation switch, "Record moves", the menu and Close; `PointBar` holds "−", "+", "Earlier",
"Later" and Delete with the value or the count. Below 840 dp they are one strip in which the bar
takes the controls' place while points are selected; in the header column they are stacked (R21).
Holding a bar button repeats it (the first repeat after 400 ms, then every 80 ms), and the run is
one undo step. `SettingList` is a `TembraMenu` whose second list is the opened effect's settings,
as the effect card's preset menu nests; it shows the marks and one effect open at a time.

**Rationale**: both are the same components in two arrangements, not one component with a shape
flag (`compose-component-design`); the nested menu exists.

**Alternatives**: a bottom sheet for the list (a second surface over the lane the user is choosing
for); the list as a full screen.

## R25. Marks and the menu on the controls

**Decision**: `Modifier.automationMark(mark)` draws the dot or the ring beside a control's name or
value inside space the label already has, and the armed ring around the control, in
`drawWithContent`: no layout changes (FR-039). `ControlMenu`, a small composable around a control,
adds the menu of FR-008 and the grip watch of R16:

- A touch held still for the platform's long-press time opens the menu without consuming anything:
  if the finger then moves past the slop, the control's own drag begins as always and the menu
  closes. Not while the setting is armed and the project plays.
- A secondary click on the control opens it. A strip's and a card's own menus take every secondary
  press in the initial pass, before anything inside sees it (011: so that the press never runs a
  primary action), and they keep doing so. `ControlMenu` registers its bounds and its opener with
  the `ControlMenuRegions` its strip or card provides; the strip's handler asks it first, and a
  press on a control opens the control's menu, any other the strip's. A control outside a strip or
  a card uses `onSecondaryClick` itself.
- The keyboard's menu key on the focused control opens it (R27).

The mark's state comes with the control's state (`StripUi`, `MasterUi`, a knob's field):
`AutomationMark` is `None`, `On`, `Off`, with `armed` beside it, mapped from the project and the
store.

**Rationale**: the fader and the knob start a drag only after the slop, so a held, unmoved touch is
free today; nothing has to be taken from them.

**Alternatives**: the mark as a small button (FR-039: it is not a target); a new parameter on every
control for the menu (the menu is the caller's, as a strip's track menu is).

## R26. "Show automation" from wherever a control is

**Decision**: the command writes a request into the store (the target, and for "Show" after a pass
the written stretch) and the screen it came from steps back: a track's settings screen and the
master effects screen call the shell's `back`, the inline form closes and the mixer sheet drops to
half height, or closes where it has one height only (a phone held sideways), through the callbacks
they already have. Timeline, which observes the store, opens the lane, scrolls the row and the
place into view (`scrollTo`, and `zoomTo` for a stretch) and acknowledges the request. Playback is
not touched.

**Rationale**: `NestedScreenRequest` leads from Timeline outwards only; a request in the shared
store needs no new navigation key and survives the screen change. A request that is state with an
acknowledgement is not lost when Timeline is not composed yet.

**Alternatives**: a navigation argument (Timeline is the start destination and takes none); an
event stream (lost between the two screens).

## R27. Keys, focus and the screen reader

**Decision**: `ShortcutCatalogue` gains "U" (the selected track's lane) and "N" (a point at the
playhead) under a new sheet group "Automation"; both are free on Timeline. A lane is one focus
target after its header in the Tab order; the point the keys are on is state (as 014's step
cursor), and the lane's own `onKeyEvent` handles FR-055's keys, consuming only what it handles. The
menu key is handled by `ControlMenu` on the focused control; its key constant is taken from the
Compose UI artifacts when it is bound, and on a keyboard without such a key (Apple's) the lane's
header gives the same commands. A point's node is adjustable (`setProgress` and the range, as the
fader's) with the four custom actions; the marks are part of their controls' names; notices are
announced by the snackbar host as today.

**Rationale**: one focus target with a cursor is what lets Left and Right walk 4 000 points; a
requester per point cannot.

**Alternatives**: every point focusable (thousands of focus nodes); new shortcuts for the control
menu's entries (the lane's header has them).

## R28. Motion, haptics, colours

**Decision**: the row's height, the clips' dimming and the other rows' move are animated together
over `TembraMotion.standardDuration` with its easing and are complete on the next frame under
reduce motion; a selected point's growth, the readout and a control gliding to its curve when
automation goes on follow 013's rules through `Animatable` and `snapTo`. The light tick for a point
that settles uses 014's `StepHaptics`. Colours are the design system's: the curve and its tint in
the track's colour as an effect's plot, grey for off (`onSurfaceVariant`), the record colour for
armed and for a growing curve (the colour the Record button and a take use). New tokens are sizes
only: the lane's heights, the lane strip, the point at rest (8 dp), the reach (22 dp), the inset
(12 dp), the node spacing (12 dp), the shortest stretch that shows a bend handle (44 dp).

**Rationale**: nothing existing is restyled (the owner's rule of 2026-11-10); the lane's look is
the plot's.

**Alternatives**: a lane colour of its own (a new colour to explain).

## R29. Notices and copy

**Decision**: the session publishes one notice at a time as state with an acknowledgement
(`SessionState.automationNotice`, the form `effectsOverloaded` has): `HandedOver(targets, step)`
after an edit that switched curves off, `Recorded(targets, stretch, step)` after a pass. Whatever
screen is in front shows it through its snackbar host with "Turn on" or "Show"; `step` is
`SessionState.historyStep` at that moment, so an action offered late is refused when the history
has moved on, as an offered undo is. "Clear automation" and the 4 000-point limit are messages of
the screen that made the change. All words are in `AutomationCopy`.

**As built** (Phase 7, T094 to T098): "Turn on" is not refused when the history has moved on; it
switches the named settings on again whatever was edited meanwhile, as FR-041 was clarified, and is
over only when another project is open. "Clear automation" is not a message of the screen that made
the change but a third notice of the session, `Cleared(target, step)`: a control's menu clears on
the same four screens a hand-over happens on, so the reason below holds for it too, and its "Undo"
is the offer that is held against `step`. The 4 000-point limit became `CurveFull` the same way in
Phase 4.

**Rationale**: a hand-over happens wherever a control is (Timeline, the mixer window, the settings
screens), and the edit itself decides it; the session is the one place that sees every edit.

**Alternatives**: each ViewModel comparing the project before and after (four copies of the rule);
the session's message channel (one screen collects it, and a hand-over happens on four).

## R30. While a take or a count-in runs

**Decision**: `AutomationController` refuses the point edits, the point bar, "Select all", "Clear
automation" and arming while `RecordingState.takeRunning`, and the UI shows them unavailable; the
session disarms everything when a count-in starts. Lanes, the list, the switch and the hand stay as
they are (FR-038).

**Rationale**: the lock is where 010 put it, in the ViewModels' layer, and the list is the spec's.

## R31. Instrumentation

**Decision**: contract `perf-instrumentation.md`. A new family `automation` with seven sections
(`laneOpen`, `pointAdd`, `pointDrag`, `laneFrame`, `writeFrame`, `passEnd`, `editToSound`) and
`engine.automationRender` for the engine's timing test; two counters (R13); a journey `automation`
with the phase `automation-load` on both platforms; a load project of its own; the baseline profile
regenerated. Three facts of the pipeline shape it:

- No helper times "a choice to its first frame": `laneOpen`, `pointAdd` and `passEnd` are two
  slices under one name, the handler's and the lane's next draw, summed (as `timeline.effectAdd`
  is).
- `PerfTrace.animation` spans a whole gesture: `pointDrag`, `laneFrame` and `writeFrame` are
  `PerfTrace.section` around each frame's work, so their sum over their count is a cost per frame.
- The pipeline gates a section's sum, not a frame: "within one frame" (SC-006, SC-015) is read from
  the sessions' frame figures and the sections' sum over count, as 013 read it, and is written into
  the evidence by hand.

`editToSound` is an interval from the publish to the callback's acknowledgement, opened and closed
by `AutomationAckWatcher` in measurement builds only (the pattern 014 gives for drums).

**Rationale**: the spec declares the names and the constitution's rule of 2026-10-08 requires them
in the same feature.

## R32. Measuring what is heard

**Decision**: the engine's own tests carry the proof, at block sizes 96, 256, 1 024 and 4 096: a
sudden change on its sample (strip) or within a step (effect), a ramp's value at every step against
the fixtures, the correction's length, no jump larger than a hand's (the strip test's `maxStep`),
bit-exactness without automation. `tools/measure-automation.py` is the loopback step on devices
(quickstart): from a recording of the load tone it reads the level along a ramp against the
expected curve (SC-003), the time from a clip's start to a sudden change (SC-005; both are places
in the same recording, so no latency enters) and the largest step (zipper).

**Rationale**: Principle III sends timing arithmetic to the engine's tests first; the device step
shows that the platform shells add nothing.

## R33. Skills (Principle VIII)

**Decision**: routed through `using-chrisbanes-skills` on 2026-12-22 with the concerns of this
plan; the owners by package are in `contracts/skills-and-audit.md`. `kotlin-api-design` owns
`core.automation` and the seam; `kotlin-control-flow` the editor, the session's `when`s and the
readers of `ProjectChange`; `kotlin-concurrency-and-flow` the recorder, the sync and the notice;
`compose-state-and-effects` the store, the controller and Timeline's wiring; `compose-performance`
the lane and the live values; `compose-component-design` the lane's parts and `ControlMenu`;
`compose-animations` the row's growth; `compose-focus-navigation` the lane's keys;
`compose-ui-testing-patterns` the `uiTest` sets; `gradle-run` every Gradle command.

## R34. Dependencies

**Decision**: none is added. The curve mathematics is the toolkit's, the thinning is thirty lines
of a textbook method, the document is `kotlinx.serialization` as it is used today (a hand-written
serializer and a nullable field, both of which the code has), the engine needs `<cmath>`.

## R35. What this plan found in the specification

Settled on 2026-12-22: `/speckit-analyze` ran, the recommended reading of each was taken at the
owner's instruction, and the specification now says so in place (its Clarifications, the session
after the analysis). Nothing here is open.

1. **SC-004** bounds a pass twice: within 1 % of the travel, and at most sixteen points a bar. A
   performance with more than eight reversals in a bar cannot meet both; R17 lets the count win
   there, and SC-004 now says so; its 20 ms is one block where a device's block is longer.
2. **FR-048** asks that no setting glide from another place's value after a jump, and **FR-047**
   keeps 013's glide for a delay's time. After a seek while playing, a delay's time and a reverb's
   pre-delay glide for 60 ms as they do under a hand; from a stopped transport they are exact from
   the first sound (a jumped start resets the racks). R10 reads FR-047's exception as covering
   FR-048, and FR-048 now names it.
3. **FR-058** makes every point an element of its own. Points closer than 12 dp at the present zoom
   share a node (R22); every point is reached by the keys and by zooming in. FR-058 now allows it.
4. **FR-008** names the keyboard's menu key; Apple's keyboards have none (R27). FR-008 now says
   "where the keyboard has one".
5. **FR-024** puts the point bar under the lane's controls in the header column; five 44 dp buttons
   need two rows there, and the bar is always in place (R21). FR-024 now says two rows.
6. **FR-053** gave the header column to every window 840 dp wide; `TimelineLayout` and the
   acceptance scenarios need 480 dp of height as well, and FR-053 now says so.
7. **FR-055** sent Tab to every point; the lane is one stop and the arrows walk its points (R27),
   and FR-055 now says so.
8. **FR-058** asks that everything a drag does can be done without one, and a run of points could
   only be marked by a drag: Shift with Enter or Space, a click with Shift held and the action
   "Select up to here" were added (FR-055, FR-056, FR-058).

Where the plan had gone past the specification, the plan gave way: a handle of an equaliser's plot
names only the settings its drag changed (FR-041); closing a lane disarms nothing (FR-031); a pass
does not end when the app leaves the foreground (FR-036); "Turn on" works whatever was edited since
(FR-041); the tint runs to the foot for every setting but pan and a band's gain (FR-014). One
addition was kept and written into the specification's edge cases: a pass onto a curve whose other
points already fill it is left unwritten. Four of these were the analysis's own choice, not put to
the owner one by one (the tint under a volume curve, a pass in the background, "Turn on" after
later edits, the full curve), and the task list brings them before the owner (T061 for the tint,
T159 for all four).
