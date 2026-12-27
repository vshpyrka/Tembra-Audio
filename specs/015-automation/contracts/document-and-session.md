# Contract: the document, the edits and the session

How curves are written into `project.json`, what each edit does to the document and to the engine,
how a control's moves are recorded, and what the session tells the screens. Spec FR-019 to FR-044,
FR-060 to FR-062, FR-064, SC-008 to SC-011; research R2, R5 to R8, R15 to R18, R29, R30; types in
[data-model.md](../data-model.md) §1, §2 and §4. It extends
`specs/009-timeline-arranger/contracts/project-document.md`,
`specs/013-track-effects/contracts/effects-session.md` and
`specs/014-drum-sequencer/contracts/document-and-session.md`.

## 1. Wire form

A track, with a volume curve, an unknown curve kept from a later version and one effect with a
curve (other fields as they are today, shown as `…`):

```json
{
  "id": "…", "name": "Vocal", "…": "…",
  "effects": { "on": true, "chain": [
    { "id": "…", "type": "eq", "on": true,
      "settings": { "…": "…" },
      "automation": [
        { "setting": "frequency", "band": 2, "on": true,
          "points": [ { "beats": 16.0, "value": 400.0, "bend": { "x": 0.5, "y": 0.1 } },
                      { "beats": 24.0, "value": 6000.0 } ] }
      ] }
  ] },
  "automation": [
    { "setting": "volume", "on": true,
      "points": [ { "beats": 0.0, "value": -Infinity },
                  { "beats": 8.0, "value": 0.0 },
                  { "beats": 32.0, "value": 0.0 },
                  { "beats": 32.0, "value": -6.0 } ] },
    { "setting": "width", "on": false, "points": [ { "beats": 4.0, "value": 0.25 } ] }
  ]
}
```

The project object gains `"masterAutomation": [ … ]` after `"masterEffects"`, of the same form with
`"volume"` as its one known setting.

| Rule | |
|---|---|
| Order of keys in a curve | `setting`, `band` (only for an equaliser's settings), `on`, `points` |
| Order of keys in a point | `beats`, `value`, `bend` (only when the stretch after it is bent) |
| Order of curves in a holder | A track: volume, pan. An effect: the order of `EffectSettings.settingsOf(type)`. Then the kept objects in the order they were read |
| An empty holder | Not written at all: no `"automation": []` anywhere |
| A value | In the control's own unit (data-model §1.5): dB with `-Infinity` for a silent fader, pan −100…100, percent, an effect setting's unit. Never a fraction of the travel (FR-060) |
| `beats` | A JSON number, at or after 0 |
| A curve object whose `setting` (with its `band`) this version does not know for its holder | Kept as the object it was, written back unchanged and after the known curves (the `"width"` curve above: a track has no such setting) |
| An effect of an unknown type | Its whole object is kept already (013), its `"automation"` with it |

`EffectSerializer` writes `id`, `type`, `on`, `settings`, then `automation` when it holds
something. `TrackAutomationSerializer`, `MasterAutomationSerializer` and
`EffectAutomationSerializer` are hand-written `KSerializer`s over a `JsonArray`: they sort the
objects into known curves (decoded with the generated `AutomationCurve` serializer) and kept ones.

## 2. Format version

| Content | `formatVersion` |
|---|---|
| A curve or a kept curve object anywhere | 3 |
| Else, a drum track (014) | 2 |
| Else | 1 |

`CURRENT_VERSION` is 3. Reading runs the identity steps 1 → 2 → 3; a version above 3 is
`DocumentTooNew`. A build from before this feature refuses a version 3 document with the notice it
has for a newer document, instead of opening the song without its fades and losing them at the next
save (research R5). `specs/009-timeline-arranger/contracts/project-document.md` gains the same
amendment 014 made for version 2: the version written follows the content.

## 3. Reading

| Found | Result |
|---|---|
| No `automation` key | No curves |
| A value outside its setting's range, a bend outside 0…1 | Held to the range |
| A point that goes back in place, a third point at one place | Dropped |
| More than 4 000 points | The points after the 4 000th are dropped |
| A known curve with no point | No curve |
| A known curve that cannot be read (a point without `beats` or `value`, a value that is not a number) | `Malformed`, as any broken field |
| `"automation"` that is not an array | `Malformed` |

## 4. Tests that pin the format

| Test | Holds |
|---|---|
| `DemoProjectGoldenFileTest`, `ProjectDocumentCodecTest.fieldOrderIsTheContractsWireOrder` | Unchanged: a project without automation is written byte for byte as before, at version 1 (or 2 with drums). The demo project gains no automation (FR-064) |
| `AutomationDocumentTest` (new, `:shared:data` `commonTest`) | The wire form above, key for key; the version table; a version 2 document opens; a version 4 document is refused |
| `AutomationKeptCurvesTest` | Unknown curves on a track, on the master and inside a known effect survive open, edit of something else, save and reopen byte for byte; an unknown effect keeps its `automation` |
| `AutomationReadingTest` | Every row of §3 |
| `specs/015-automation/fixtures/automation-project.json` (new golden file) | A project with every kind of curve; encoded byte for byte |

## 5. Edits and the engine

`ProjectEditor.apply` gains the seven edits of data-model §1.8 and the hand-over in five existing
ones; its `when` stays exhaustive. `ProjectSession.applyToEngine` and `coalesces` gain a branch for
each; `ProjectChange.between` and `AutomationCopy.step` name them.

| Edit | Engine calls after it (transport open) | Joins the step before it |
|---|---|---|
| `AddAutomationPoint` | `setAutomation(curve)` | No |
| `MoveAutomationPoints` | `setAutomation(curve)` | Yes, after a move of the same target, `first` and count |
| `RemoveAutomationPoints` | `setAutomation(curve)`; when the curve is gone, the plain value first, then `setAutomation` without points | No (a held Delete in the point bar is closed as one step by the 500 ms rule) |
| `SetAutomationBend` | `setAutomation(curve)` | Yes, after a bend of the same target and stretch |
| `SetAutomationOn(on = true)` | `setAutomation(curve)` | No |
| `SetAutomationOn(on = false)`, `ClearAutomation` | The plain value by its own setter, then `setAutomation` without points | No |
| `RecordAutomation` | `setAutomation(curve)` for each written setting | No |
| `SetGain`, `SetPan`, `SetMasterVolume`, `AdjustEffect`, `SetEffectSettings` that switched a curve off | Their own setter as today, then `setAutomation` without points for each curve switched off | As today |
| `AddTrack`, `DeleteTrack`, `MoveTrack`, the imports, `AddEffect`, `RemoveEffect`, `MoveEffect`, a change that makes an effect use or stop using a setting (a band's type, "Sync") | As today, then `setAutomationTable(all, withNextArrangement)`, `withNextArrangement` when the step published an arrangement | As today |
| Opening the transport | The strips' curves as `setAutomationTable(all, withNextArrangement = true)` with the first arrangement; the whole table again, alone, once the racks' bind has given the effects their handles | |
| Undo, redo | `restore` as today, then `setAutomationTable(all, withNextArrangement = false)`: last, after every stored value the step restored (rule 2). A step that changed the tracks' order also sends the table with `withNextArrangement = true` in the block of its arrangement, so no curve meets a track at its old index. Either call is skipped when the engine already holds exactly these curves | |

Rules:

1. **What plays.** `AutomationMapper.playing(project, handles, held)` lists a curve when it is on,
   its setting resolves, its effect has a handle and is using the setting, and no hand is writing
   it (`held`, §6). Everything else is absent from the engine.
2. **The plain value goes first.** Before a curve leaves the engine, the session sends the
   setting's stored value by its own setter, so the setting never falls back to a value the engine
   kept from an earlier hand.
3. **One curve, one call.** The document's lists are persistent: a curve that an edit did not touch
   is the same object and is not sent again.
4. **The transport closed.** Nothing is sent; opening it sends the table.
5. **Values in a hurry.** While a point is dragged, each step is one `MoveAutomationPoints` and one
   `setAutomation`: the sound follows within a block and 10 ms (FR-029).
6. **A setting by hand** switches its automation off in the same edit and the same undo step
   (FR-041). The session then posts `AutomationNotice.HandedOver` (§7). A touch that changes
   nothing switches nothing off: the controls report only moves, a caller issues a value edit only
   when the value differs from the one on show (the curve's at the playhead when the setting
   follows one), and `ProjectSession.edit` returns early when an edit leaves the project as it was
   (014).
7. **`moved`.** The caller of `AdjustEffect` and `SetEffectSettings` names the settings the hand
   changed: a knob its own; a handle of an equaliser's plot those of its band's frequency and gain
   whose value on show the drag changed, so that a drag to the side leaves the gain's curve on
   (FR-041), and the width for its wheel; a preset and "Reset to default" every setting whose value
   on show (the curve's at the playhead when it follows one, else the stored one) differs from the
   new one (FR-061). A double tap that returns a control to its default names its setting whenever
   the value on show is not the default, even when the stored value already is. The settings such
   a control reports are then the ones the effect holds, which say nothing of which control sent
   them, so the control says it by name: a knob through `RackCallbacks.onReturn(id, key)`, an
   `AdjustEffect` of the stored settings that names the key and joins the gesture's step; a plot's
   handle through `RackCallbacks.onHome(id, settings, moved)`, a `SetEffectSettings` that names
   those of the handle's settings the double tap moved from where they were seen. Either is an edit
   only where it changes a stored value or a named setting's curve is on.
8. **`at`.** The session passes the playhead's place (the audible position while playing, else the
   stopped playhead) to `SetAutomationOn`, `ClearAutomation` and `RemoveAutomationPoints`.

## 6. Recording a pass (`AutomationRecorder`)

The recorder belongs to the session and runs on the main thread. A setting is written while it is
armed (the view store), the project plays, no take or count-in runs, and a hand is on its control.

| Moment | What the recorder does | Engine |
|---|---|---|
| Grip (a finger or a pointer goes down on an armed setting's control during playback) | Begins a stretch at the place of §8 with the value the control shows; adds the setting to `held` | The plain value by its setter (the value on show), then `setAutomation` without points: the control now drives the sound |
| A move (`SetGain`, `SetPan`, `SetMasterVolume`, or a `moved` setting of `AdjustEffect`, handed over by `ProjectSession.edit` before the editor) | Appends (place, travel) to the stretch. The edit is not applied for this setting; what else it changes goes on to the editor | The setter the edit would have called, at once |
| A step from the keys or the wheel, with no grip | Begins a stretch with the first step, as a grip does; ends it 500 ms after the last | The same |
| A hand that went down on an armed setting's control before the project played, or stayed down over a pause | Nothing until its first move during playback, which begins a stretch as a grip does: the stretch is that hand's and ends with its release, not after 500 ms (FR-032). A hand that rests and never moves writes nothing | The same, from that move on |
| The playhead jumps while a stretch is open (a seek, a wrap of the repeat) | Ends the stretch at the place playback left, without a return; begins a new one at the new place with the control's value | None |
| Release | Ends the stretch: thins it (§8), adds the return of FR-033, splices it into the setting's working curve with `AutomationSplice`; removes the setting from `held` | `setAutomation(working curve)`: the setting follows it from the released value on |
| The pass ends (playback pauses, stops or reaches its end; not when the app leaves the foreground, where playback and the pass go on, FR-036) | Ends open stretches as a release does. If anything was written: one `RecordAutomation` with every write of the pass, in the order they ended; disarms the written settings; posts `AutomationNotice.Recorded`. Clears the working curves | `setAutomation` for each written setting, from the edit |
| A count-in starts | Disarms every setting; an open pass ends first | |
| The armed setting is disarmed, or its track or effect is removed (closing its lane disarms nothing, FR-031) | An open stretch of it is dropped unwritten; finished stretches of this pass stay and are committed at its end | `setAutomation` of what the document holds |

Rules:

1. **One undo step.** Nothing of a pass is in the history until its end; then it is one step
   (FR-036). Undo removes the whole pass and leaves the setting as it was before it, its switch
   included.
2. **No hand-over while writing.** A move of a written setting never reaches the editor, so
   FR-041's switch does not run for it. A move of an armed setting while the project is not playing
   is an ordinary edit and hands the setting over.
3. **The working curve** is what the lane draws (FR-035) and what the controls show (FR-040) for a
   written setting until the pass ends. It is never saved.
4. **Several settings** are written at once, each with its own stretches (FR-037); one edit that
   moves two armed settings (an equaliser's handle) appends to both.
5. **The watch.** While at least one stretch is open, the recorder reads the transport once a frame
   (16 ms) to see a wrap of the repeat; seeks come from the session itself. It runs in the
   session's scope, on the main dispatcher, and is cancelled when the last stretch ends.
   **A seek on its way.** The engine takes a seek in its callback, a block after the session handed
   it over, and the transport reads the place playback left until then. From the session's word
   that it seeks until the transport reads the new place, everything is written at the place the
   seek goes to: a move, a stretch that begins, a stretch that ends. Whether the engine has taken
   the seek is read off the block the transport names (a seek back: a block before the one playback
   was leaving; a seek ahead: a block at the place asked for), and after 200 ms the transport is
   believed whatever it reads. A stretch that a jump set down and that ends before playback ran
   through any of it writes nothing.
6. **A full curve.** A setting whose curve would pass 4 000 points is thinned further until it
   fits; when the points outside the written stretches already fill the curve, the setting is left
   unwritten and `AutomationNotice.CurveFull` is posted. At the end of a pass it is posted after
   `Recorded`: one notice waits at a time (§7), and of the two the one that must be said is what
   was not written; the written settings are in their lanes and in the history. The same notice
   is posted when the editor refuses the pass's edit because a curve has no room, which only an
   undo or a redo under the open pass can bring about.
7. **Tests** drive the recorder with `FakeAudioEngine`, a scripted transport and a test dispatcher:
   no test needs a device's audio.

## 7. What the session publishes

| Member | Meaning |
|---|---|
| `SessionState.automationNotice: AutomationNotice?` | One notice at a time, state that stays until the screen in front has shown it and called `automationNoticeShown(notice)`, which takes it down only while it is still the one that waits and says whether it is to be shown (a `HandedOver` none of whose settings still has a curve that is off is taken down unshown: it waited behind another message until it had nothing left to say); a newer notice replaces an unshown one. `HandedOver(targets, step)`: "Automation off: Volume, Track 1" with "Turn on" (two settings are both named, more than two are counted: "Automation off: 3 settings"). `Recorded(targets, from, to, step)`: "Recorded: Tone, Track 1" with "Show", counted the same way; "Show" opens the lane of the first. `Cleared(target, step)`: "Automation cleared" with "Undo", posted after every applied `ClearAutomation` (FR-044); the "Undo" is one step back and is good only while the removal is the latest step of the project it was made in, so the message is taken down when another step is (the form a removed effect's "Undo" has, 013). `CurveFull(target, serial)`: FR-020's message. `step` is the history's step at the time: it tells two notices of the same settings apart and is what a cleared curve's "Undo" is held against; a full curve leaves no step, so the session counts those notices in `serial`. A hand-over is posted for a hand's edit only: not for a move a pass took, the switch, an undo or a redo. Its "Turn on" stays good whatever is edited meanwhile, for as long as there is something to turn on: the message is taken down when every setting it names follows its curve again or has lost it (an undo, the lane's switch, "Clear automation"), and when another project is open |
| `turnAutomationOn(notice)` | Applies `SetAutomationOn(on = true)` as one step to those of the notice's settings that still have a curve that is off, whatever was edited since (FR-041); a setting whose curve is gone or on again is left as it is |
| `automationValues: AutomationTelemetry` | `valueOf(target): LiveValue?` and `settingsOf(rack, effect): LiveSettings?` (data-model §4.3): the curve's value at the audible place, read in draw lambdas only |
| `recorder` commands | `grip(target)`, `release(target)`, called by the controls' wrapper; arming itself is the view store's |

Undo and redo answer `ProjectChange.AutomationChanged` first when a step changed a curve, and the
screen that is not showing the lane says "Undone: Volume automation, Track 1" (FR-030), as it does
for a rack's steps.

## 8. Places

| Need | Rule |
|---|---|
| The place of a recorded move | `positionFrames + (now − blockTimeNanos) × sampleRate`, held to at most one block ahead, through the tempo map: the frame the engine is rendering when it takes the value |
| The place a control shows a value for | The audible position (`audiblePositionSeconds`), which is also where the playhead is drawn |
| The place of "Add point at playhead", "N" and `at` | The audible position while playing, the stopped playhead otherwise, then Snap |
| Where a point may rest | `PointPlacement.place(wanted, earlier, later, grid, gap)`: the nearest grid line, or a neighbour's place when it is nearer (FR-018); never before `earlier` or after `later`; one `gap` short of a place two points already share (FR-026). `gap` is the grid step with Snap on, else the beats of 4 dp |
| Where a value may rest | Released within 2 % of the travel of the default, a setting that settles rests on the default (FR-022) |

## 9. Locks

While `RecordingState.takeRunning` (a count-in or a take): `AutomationController` refuses point
edits, the point bar, "Select all", "Clear automation" and arming, and the screens show them
unavailable. Lanes, the list, the switch and changes by hand stay available, and a hand still
switches a setting's automation off (FR-038). Undo and redo are refused then, as today.

## 10. Tests

| Test (`commonTest`) | Holds |
|---|---|
| `AutomationEditorTest` | Every edit's result and every refusal; a point added on a bent stretch leaves every value unchanged; the last point removed takes the value at `at` |
| `AutomationHandOverTest` | SC-009: 200 random changes by hand (faders, pans, the master, knobs, a plot's handle dragged to the side, presets, "Reset to default", a double tap to a default that is already stored) always leave the changed settings off and every other curve as it was, and undo restores value and switch together |
| `AutomationRandomEditsTest` | SC-008: 200 random automation edits (points, bends, passes, switches, clears, effects moved and removed) and their undos return the first document exactly; saved and reopened it is equal |
| `AutomationClipIndependenceTest` | SC-011: 100 random clip edits leave every curve as it was; a tempo of 124, then 160, then 90 leaves every point's beats |
| `AutomationSpliceTest` | A write on no curve, before, inside, across and after the old points; the cut of a bent stretch; two writes in one pass; a pass over a repeated passage |
| `AutomationEngineSyncTest`, `AutomationMapperTest` | The table of §5 call by call on `FakeAudioEngine`; rule 2's order; unused settings and held ones are absent; indices follow a moved track |
| `AutomationRecorderTest` | Every row of §6; one undo step; the places of §8 with a scripted transport; a wrap ends and restarts a stretch; a count-in disarms and a closed lane does not; two controls held at once; the pass goes on in the background |
| `PointPlacementTest`, `ThinPointsTest` | The table of cases; SC-004's bounds on recorded sweeps |
| `ProjectChangeAutomationTest`, `AutomationCopyTest` | The names of undone steps and every string |
