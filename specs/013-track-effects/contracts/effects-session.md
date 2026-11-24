# Contract: the document, the edits, the session and the state holders — racks, undo, the engine in step

How a rack is stored, changed, undone, kept in step with the engine and handed to the screens.
Spec FR-009, FR-012 to FR-015, FR-038, FR-054, FR-056 to FR-062, FR-068; SC-007, SC-012.
Research R2, R15 to R18, R21, R22. Types and fields: [data-model.md](../data-model.md) §1, §2, §4.

## Document and core

1. **Fields.** `Track` gains `effects: EffectRack = EffectRack.Empty` after `pan`; `Project`
   gains `masterEffects: EffectRack = EffectRack.Empty` after `countIn` (the wire-order rule
   of 009's document contract). `ProjectDocument.CURRENT_VERSION` stays 1, as it did for `pan`
   and `countIn`: both fields have defaults and an older document reads as empty racks
   (FR-068). `encodeDefaults` writes them, so the demo golden, the fixture file and
   `fieldOrderIsTheContractsWireOrder` change with the field table of
   `specs/009-timeline-arranger/contracts/project-document.md`.
2. **Shape on the wire.**

   ```json
   "effects": { "on": true, "chain": [
     { "id": "…", "type": "compressor", "on": true,
       "settings": { "threshold": -18.0, "ratio": 4.0, "attack": 10.0, "release": 150.0, "knee": 6.0, "makeup": 0.0 } },
     { "id": "…", "type": "delay", "on": true,
       "settings": { "sync": true, "note": "1/4", "timeMs": 350.0, "feedback": 0.35, "damping": 0.3, "pingPong": false, "mix": 0.3 } } ] }
   ```

   Types on the wire: `distortion`, `eq`, `compressor`, `reverb`, `delay`. Settings hold values
   in the units of the DSP contract, never knob travel; a synced delay holds its note value
   (Principle V).
3. **An effect of an unknown type is kept.** `EffectSerializer` reads the object as JSON,
   maps a known `type` to its settings class and anything else to `UnknownEffectSettings(type,
   raw)`, which is written back as it was read (FR-038). This is the one exception to rule 3
   of 009's document contract ("unknown content is not preserved"); that contract is amended
   with it. Unknown keys inside a known effect are still ignored.
4. **No value throws.** Settings classes hold plain values; ranges are reported by
   `ProjectValidator` (`EffectSettingOutOfRange`, `RackTooLong`, a duplicate effect id) and
   refused by `ProjectEditor`, the pattern of `Pan`, so a bad value makes a project invalid
   with a reason instead of unreadable.
5. **Edits** (each its own file in `core.project`, pure; new ids arrive as constructor
   defaults from `IdGenerator.effectId()`):

   | Edit | Applies | Rejections |
   |---|---|---|
   | `AddEffect(target, type, id)` | appends an effect of `type` at its defaults, on | `UnknownTrack`, `RackFull` (8) |
   | `RemoveEffect(target, id)` | removes it | `UnknownTrack`, `UnknownEffect` |
   | `MoveEffect(target, id, direction)` | swaps it with its neighbour (`MoveDirection`, as `MoveTrack`) | `UnknownEffect`, `EffectAtEnd` |
   | `SetEffectOn(target, id, on)` | the effect's switch | `UnknownEffect` |
   | `SetRackOn(target, on)` | the rack's switch | `UnknownTrack` |
   | `SetEffectSettings(target, id, settings)` | replaces the settings (a chip, a band's switch, a preset, a reset) | `UnknownEffect`, `EffectTypeMismatch`, `EffectSettingOutOfRange` |
   | `AdjustEffect(target, id, settings)` | the same change, made by a continuous gesture | the same |

   `RackTarget` is `Track(id)` or `Master`. An unknown effect accepts only remove and move.
6. **Presets.** `EffectPresets.of(type): List<EffectPreset>` with "Default" first (DSP
   contract's table); `EffectPresets.nameOf(settings): String?` returns the preset whose
   values the settings equal, so the card's caption needs no stored field (FR-062).
7. **What an undone step was.** `ProjectChange.between(before, after): ProjectChange?` names
   the first difference between two documents in a fixed order: a rack (`EffectAdded`,
   `EffectRemoved`, `EffectMoved`, `EffectSwitched`, `RackSwitched`, `EffectSettingChanged`
   with the first setting that differs), then clips, tracks, tempo, signature, master volume
   and the project's own fields. Pure; the history keeps snapshots only, as today.

## Session (`ProjectSession`, `EffectsEngineSync`, `ui.session`)

1. **Coalescing.** `coalesces` gains: `AdjustEffect` coalesces with a preceding `AdjustEffect`
   of the same target and effect; the six other edits never coalesce. `closeEditGroup()` ends
   a run, called on every gesture's release and, for key and wheel steps, 500 ms after the
   last step (FR-014); two controls of one effect held together share one step until the
   first is released. The three exhaustive `when`s (`ProjectEditor.apply`, `applyToEngine`,
   `coalesces`) gain the seven branches; none gets an `else`.
2. **The engine in step.** `EffectsEngineSync` (a plain class owned by the session, no
   coroutine of its own) holds `handles: Map<EffectId, Int>` for the open transport:

   | When | Calls |
   |---|---|
   | a transport is bound (`pushEngine`) | on `EngineDispatchers.blocking`, inside the existing bind: `createEffect` for every effect, each followed by `setEffectOn(false)` where it is off (before any rack names it: the final review of 2026-11-16), `setRack` and `setRackOn` for every target with effects; the map is cleared first because a new transport has none |
   | `AddEffect` | `createEffect(kind, values)`, `setRack(target, handles)` |
   | `RemoveEffect` | `setRack` without it, `destroyEffect` |
   | `MoveEffect` | `setRack` in the new order |
   | `SetEffectOn`, `SetRackOn` | `setEffectOn`, `setRackOn` |
   | `SetEffectSettings`, `AdjustEffect` | `setEffectParam` for each value that differs from the one last sent (one for a knob, two for an equaliser node); `setEffectParams` when more than four differ (a preset) |
   | an edit that moves track indices (add, delete, move, import as tracks) | after `pushArrangement`: `setRack` for every target whose index or chain changed |
   | undo and redo (`restore`) | the difference of the two documents: create, destroy, racks, switches, values |
   | `SetTimeSignature` | the beats of every delay in time with the project, when the beat unit changed |
   | an effect of an unknown type | never created and left out of every `setRack`: it has no handle and the sound passes it (FR-038) |

   Every call is synchronous and bounded (ABI contract): a setting is an atomic store; a
   create is under a millisecond and never waits behind `commands_`. Only the bind runs many
   creates and is therefore off the main thread.
3. **Delay in time.** `NoteValue.beatsOf(signature)` gives the beats sent as setting 2; the
   engine follows the tempo itself, so `SetTempo` sends nothing for effects. Switching Sync is
   `DelaySettings.withSync(on, tempo, signature)`: on takes `NoteValue.nearest` of the current
   time, off keeps the note's time at the project's tempo, at most 2 000 ms (FR-034).
4. **Readings.** `EffectTelemetry` (`fun interface`, `read(frameNanos, into: EffectLevels)`)
   reads the engine at most once per frame time, the pattern of `MixTelemetry`.
   `watchEffect(id): Int` returns a slot (0…7) and counts holders; `unwatchEffect(slot)`
   releases it; a ninth watcher gets −1 and its card shows no live marker. A card holds a
   slot while it is open, its effect sounds and the effect is a compressor, an equaliser or
   a distortion (`EffectUi.showsPlayingSound`; the hosts' wiring `WatchPlayingSound` takes
   and gives back the slots, `RackController` carries them in `EffectUi.watchSlot`); a
   reverb's and a delay's card, a collapsed card and one that does not sound hold none
   (amended 2026-11-24, T178: until then an open compressor's card only; FR-073 to FR-076).
5. **Overload.** The session counts under-runs from the health it already reads once a
   second. Three or more within ten seconds while any effect sounds set
   `SessionState.effectsOverloaded` for the open project; `overloadNoticeShown()` records
   that a screen displayed the notice (FR-056) and counts `audio.overloadNotices`.
6. **History steps.** `undo()` and `redo()` return the `ProjectChange` of the step, so the
   screen in front can say what changed when it is not on show (FR-015).
   `SessionState.historyStep` counts the steps the open project's history has taken: every
   applied edit (one that joins the step before it included), undo and redo is one more;
   the metronome toggle and the count-in, which are no history, are none. A message that
   offers to undo one step, a removed effect's "Undo" (FR-012), keeps the count it was sent
   at: while the count stands its step is the latest; once it has moved, the message is
   withdrawn and its action does nothing (amended 2026-11-23, the review's 6-1).
7. **Counts.** `Project.effectCount(target)` and `Project.effectsSounding(target)` are
   derived extensions used by the track menu, the master strip's button and the tests of
   SC-012.

## State holders

| Holder | Owns | Rules |
|---|---|---|
| `RackController` (plain class, `ui.effects`) | the mapping `(Project, RackTarget, RackViewState, SessionState) → RackUi` and every rack intent: `add(type)`, `remove(id)`, `move(id, direction)`, `setOn(id, on)`, `setRackOn(on)`, `adjust(id, settings)`, `choose(id, settings)`, `settled()`, `stepSettled()` (the 500 ms close, launched in the owner's scope), `preset(id, preset)`, `reset(id)`, `toggleCard(id)`, `selectBand(id, band)`, `undo()`, `redo()` | built by a ViewModel with its scope; launches nothing in its constructor; refuses undo and redo while a take runs, as the Timeline does |
| `RackViewStore` (`@SingleIn(AppScope)`, `ui.effects`) | `RackViewState` per target for the open project: the open cards, the selected band per equaliser, the screen's scroll offset | cleared when another project opens; never saved (FR-007) |
| `TrackSettingsViewModel` (extended) | `uiState.rack: RackUi`, `canUndo`, `canRedo`, `messages`; a `RackController` re-pointed by `open(trackId)` | one instance serves the settings screen and the inline row, as today |
| `MasterEffectsViewModel` (new) | `uiState: StateFlow<MasterEffectsUiState>` (`rack`, `transport`, `canUndo`, `canRedo`), `messages`, the transport intents | registered in the Metro map and in `TestViewModelFactory` |
| `NestedTransport` (plain class) | the `TransportUiState` mapping and the transport intents the track settings ViewModel has today, extracted unchanged so both screens share them | no behaviour change; the existing ViewModel tests stay green |
| `TimelineViewModel` (extended) | `openTrackEffects(id)` (selects the track; inline: expands it and closes the mixer sheet; otherwise asks the shell for the settings screen with the section in view), `effectCount` on `TrackUi`, `effects`/`effectsSounding` on `MasterUi`, the message for a step that is not on show | |
| `ShellViewModel` / `ShellUiState` (extended) | `nested: NavKey?` replaces `trackSettings` and holds `TrackSettingsKey(trackId, section)` or `MasterEffectsKey`; `openMasterEffects()`; `back()` pops it first. Since 2026-11-24 (T184, FR-006): `moveTrackSettingsInline()` closes a track's settings screen and sets `inlineTrackSettings: TrackId?`, the track the Timeline is to expand inline, which the Timeline answers with `inlineTrackSettingsTaken()`; the settings entry (`TrackSettingsEntry`) asks for it when the Timeline's layout for the entry's own size shows settings inline; any other screen or destination ends a hand-over not yet taken; the master's screen is never moved. `closeNested()` is gone: the Timeline, not composed under the screen, never had the chance to call it | only while Timeline is selected, as today |

**Keys.** `ShortcutAction.TrackEffects` (`e`, Timeline scope) joins the catalogue, the copy,
`TimelineShortcuts`, the dispatcher and the test targets (FR-057). The keys of a focused knob
or handle are listed for the shortcut sheet in a scope `Effects` after `Mixer` (seven actions:
a step in each of the four directions, a page up and down, home) and routed by the dispatcher
to an `effects` target (`EffectShortcuts`: `step(dx, dy)`, `page(direction)`, `home()`); a
focused control resolves its own keys through the catalogue and is that target itself, so the
sheet lists exactly the keys the controls answer (FR-065). The two nested screens
handle the catalogue's undo, redo, play and skip-to-start chords through a
`NestedTimelineShortcuts` target that declines every other action, since the Timeline's own
registration is out of composition while a nested screen is on top (FR-015).

**The mixer window** (012 FR-021a). `WindowCapabilities` gains `openMasterEffects()`: the
Android binding brings the main window to the front with a request the shell turns into
`openMasterEffects()`; the iOS binding does nothing (FR-059).

## Tests (first)

- `commonTest`, core: `EffectRackTest`, one `…SettingsTest` per type (defaults equal the
  spec's, clamping, the settings' list of values in the ABI's order), `NoteValueTest`,
  `EffectPresetsTest` (every preset differs from Default; `nameOf`), `ProjectEditorEffectsTest`
  (each edit and each rejection; eight then `RackFull`; 200 random edits undone return the
  first document exactly, SC-007), `ProjectChangeTest`, `ProjectValidatorTest` (+).
- `commonTest`, data: `ProjectDocumentCodecTest` (+ an old document reads empty racks; a rack
  round-trips; an unknown type survives a round trip unchanged; the field order; the golden),
  `EffectSerializerTest`.
- `commonTest`, engine: `FakeAudioEngineTest` (+ the nine calls, scripted readings).
- `commonTest`, ui: `EffectsEngineSyncTest` (each row of the table above as the exact list of
  fake calls; a drag sends one value per step; a preset sends one block; a bind creates all;
  indices after a track move), `ProjectSessionTest` (+ a run of adjustments is one undo step
  until the group closes; a chip is its own step; undo returns its change; the overload flag
  after three under-runs in ten seconds and not before), `RackControllerTest`,
  `RackViewStoreTest`, `TrackSettingsViewModelTest` (+), `MasterEffectsViewModelTest`,
  `TimelineViewModelTest` (+ `openTrackEffects` in both layouts, the mixer closing, counts),
  `ShellViewModelTest` (+ the nested key), `ShortcutCatalogueTest` (+ `e`, the `Effects`
  scope), and the randomised agreement test of SC-012 (`RackAgreementTest`).
- Device and simulator: `NativeAudioEngineEffectsTest` (create, rack, a tone through a
  compressor read back through `readEffects`; the reference chain's steady level within
  0.1 dB of the host's constant on both platforms, SC-007), `NativeAudioEngineEffectsCostTest` (1 000
  `setEffectParam` on the main thread: median under 50 µs; ten `createEffect` of a delay:
  median under 1 ms, none over 8 ms), `NativeAudioEngineBlockingDispatchTest` (+ none of the
  effect calls dispatches).
