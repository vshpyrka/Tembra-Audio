# Data model: Track and Master Effects (feature 013)

Phase 1 of the plan. Types by layer; every type is one file (constitution Principle VII).
Research references: [research.md](research.md); ranges, defaults and formulas:
[contracts/effect-dsp.md](contracts/effect-dsp.md).

## 1. Document (`:shared:core`)

`audio.tembra.core.effects`:

| Type | Fields / shape | Rules |
|---|---|---|
| `EffectId` (value class) | `value: String` | from `IdGenerator.effectId()`; unique across the project (the validator's one set of ids) |
| `EffectType` (enum) | `Distortion`, `ParametricEq`, `Compressor`, `Reverb`, `Delay`; `wire: String` (`distortion`, `eq`, `compressor`, `reverb`, `delay`); `kind: Int` (1…5, the ABI's) | the picker's order |
| `EffectRack` | `on: Boolean = true`, `chain: PersistentList<Effect> = persistentListOf()`; `Empty`; `MAX = 8`; `sounding: Int` | serialisable; a rack that is off keeps each effect's own switch |
| `Effect` | `id: EffectId`, `on: Boolean = true`, `settings: EffectSettings`; `type` derived | serialised by `EffectSerializer` as `{id, type, on, settings}` |
| `EffectSettings` (sealed interface) | `type: EffectType?`; `values(): FloatArray` in the ABI's order; `clamped()` | closed: the five below and `UnknownEffectSettings` |
| `DistortionSettings` | `character: DistortionCharacter = Tube`, `drive: Float = 0.35f`, `toneHz: Float = 8000f`, `mix: Float = 1f`, `outputDb: Float = 0f` | |
| `DistortionCharacter` (enum) | `Tube`, `Tape`, `Clip` | |
| `EqSettings` | `bands: PersistentList<EqBand>` of exactly four; `Default` (the flat four of FR-024) | the validator refuses another count |
| `EqBand` | `on: Boolean = true`, `type: EqBandType`, `frequencyHz: Float`, `gainDb: Float = 0f`, `width: Float = 1f`, `slope: EqSlope = Db12` | a setting its type does not use is kept (the gain returns with a type that has one) |
| `EqBandType` (enum) | `LowCut`, `LowShelf`, `Bell`, `Notch`, `HighShelf`, `HighCut`; `hasGain`, `hasWidth`, `hasSlope` | |
| `EqSlope` (enum) | `Db12`, `Db24` | |
| `CompressorSettings` | `thresholdDb = -18f`, `ratio = 4f`, `attackMs = 10f`, `releaseMs = 150f`, `kneeDb = 6f`, `makeupDb = 0f` | |
| `ReverbSettings` | `decaySeconds = 1.8f`, `preDelayMs = 20f`, `damping = 0.4f`, `mix = 0.25f` | |
| `DelaySettings` | `sync: Boolean = true`, `note: NoteValue = Quarter`, `timeMs: Float = 350f`, `feedback = 0.35f`, `damping = 0.3f`, `pingPong = false`, `mix = 0.3f` | both fields are stored; `withSync(on, tempo, signature)` switches as FR-034 says: on takes `NoteValue.nearest` of the current time, off keeps the note's time at the project's tempo, at most 2 000 ms |
| `NoteValue` (enum) | the ten of FR-034; `quarterNotes: Double`; `label: String`; `beatsOf(signature): Double`; `nearest(ms, tempo, signature)` | twice the beats where the signature counts eighths, as `GridSize.beatsOf` |
| `UnknownEffectSettings` | `wireType: String`, `raw: JsonObject` | kept and rewritten unchanged; no values for the engine (the sound passes) |
| `EffectSetting` | `id` (the wire key), `name`, `range`, `default`, `law: SettingLaw`, `unit: SettingUnit`; `travelOf(value)`, `valueOf(travel)`, `step`, `page`, `format(value)` | one list per type (`EffectSettings.settingsOf(type)`) drives every knob, key step and readout (FR-019) |
| `SettingLaw` (enum) | `Linear`, `Logarithmic`, `RatioCubic` | DSP contract, "Law" |
| `SettingUnit` (enum) | `Percent`, `Hertz`, `Decibel`, `Milliseconds`, `Seconds`, `Ratio`, `Width` | `format`: "450 Hz" / "3.2 kHz", "12 ms" / "2.4 s", "+4.2dB", "4:1", "64 %" |
| `EffectPreset` | `name: String`, `settings: EffectSettings` | |
| `EffectPresets` (object) | `of(type): List<EffectPreset>`, `nameOf(settings): String?` | "Default" first; the DSP contract's table |
| `RackTarget` (sealed interface) | `Track(id: TrackId)`, `Master` | |
| `EffectSerializer` | `KSerializer<Effect>` over a `JsonObject` | known types by their own serializers with defaults; anything else to `UnknownEffectSettings` |

`audio.tembra.core.effects.plot` (what each plot draws, pure):

| Type | Shape | Rules |
|---|---|---|
| `PlotFrame` (mutable, reused) | `curves: Array<MutableCurve>` (at most 2), `points: FloatArray` (handles and nodes, x and y), `bars: FloatArray` (x and height, at most 7), `markers: FloatArray` (vertical lines), `grid: FloatArray`; counts | units of the plot's square; one per plot, filled in place |
| `DistortionPlot`, `EqPlot`, `CompressorPlot`, `ReverbPlot`, `DelayPlot` (objects) | `fill(settings, into: PlotFrame)`; `handles: List<PlotHandle>`; `drag(settings, handle, x, y): Settings`; `step(settings, handle, dx, dy): Settings`; `describe(settings): String` | the DSP contract's curves and handles; `EqPlot.fill` takes the tempo-free response, `DelayPlot.fill` the tempo and signature for its beat lines |
| `PlotHandle` | `id: String`, `horizontal: EffectSetting?`, `vertical: EffectSetting?`, `limit: HandleLimit` | |
| `Biquad` | `b0, b1, b2, a1, a2: Double`; `magnitudeDb(frequencyHz, rate)`; factories per band type | the cookbook's formulas, the same as the engine's `biquad.h` |
| `Saturator` | `shape(x, character, drive)`, `level(character, drive)` | the DSP contract's `S` and `k` |
| `CompressorCurve` | `outDb(inDb, settings)` | the gain computer |
| `PlotAxis` | `frequency(hz)`, `decibel(db, low, high)`, `time(seconds, span)`, `beats(beats, span)` and their inverses | the square-root time axes of reverb and delay |

`audio.tembra.core.project` (extended):

| Type | Change |
|---|---|
| `Track` | `effects: EffectRack = EffectRack.Empty` appended after `pan` |
| `Project` | `masterEffects: EffectRack = EffectRack.Empty` appended after `countIn` |
| `AddEffect`, `RemoveEffect`, `MoveEffect`, `SetEffectOn`, `SetRackOn`, `SetEffectSettings`, `AdjustEffect` | the seven edits of the session contract, each `: ProjectEdit` |
| `EditRejection` | `UnknownEffect`, `RackFull`, `EffectAtEnd`, `EffectTypeMismatch`, `EffectSettingOutOfRange` |
| `ValidationFailure` | `RackTooLong`, `EffectSettingOutOfRange`, `EqBandCount`; effect ids join the duplicate check |
| `ProjectChange` (sealed interface) | `EffectAdded`, `EffectRemoved`, `EffectMoved`, `EffectSwitched`, `RackSwitched`, `EffectSettingChanged(target, type, setting)`, `ClipsChanged`, `TracksChanged`, `TrackChanged(id, field)`, `ProjectFieldChanged(field)`; `between(before, after)` |
| `ProjectDerived` | `rack(target)`, `effectCount(target)`, `effectsSounding(target)`, `anyEffectSounding` |
| `IdGenerator` | `effectId()` |

## 2. Engine seam (`:shared:engine`, `audio.tembra.engine`)

| Type | Fields | Notes |
|---|---|---|
| `EffectsAudio` (interface; `AudioEngine` extends it) | `fun createEffect(kind: Int, values: FloatArray, count: Int): Int` (the handle, 0 when refused), `fun destroyEffect(handle: Int)`, `fun setRack(target: Int, handles: IntArray, count: Int)`, `fun setRackOn(target: Int, on: Boolean)`, `fun setEffectOn(handle: Int, on: Boolean)`, `fun setEffectParam(handle: Int, index: Int, value: Float)`, `fun setEffectParams(handle: Int, values: FloatArray, count: Int)`, `fun watchEffect(slot: Int, handle: Int)`, `fun readEffects(into: EffectLevels)` | none suspends; target 64 is the master; bound per call in the ABI contract |
| `EffectLevels` (mutable, one per reader) | `block: Long`, `reductionDb: FloatArray(8)`, `inputDb: FloatArray(8)`, `activeMask: Int`; `copyFrom`, `clear` | filled from the seqlock; read in draw lambdas and by the 10 Hz mirror |
| `AudioHealth` (extended) | `brokenOutput: Long` | |
| `FakeAudioEngine` (extended) | `effects: Map<Int, FakeEffect>` (kind, values, on), `racks: Array<IntArray>`, `rackOn`, `watched`, `scriptedEffects: (block: Long, into: EffectLevels) -> Unit`; `calls` entries `createEffect(3)=1`, `setRack(0,[1,2])`, `setEffectParam(1,0,-18.0)`, … | the JVM tests assert the exact call lists |
| `PerfSection` (extended) | `TIMELINE_RACK_OPEN`, `TIMELINE_MASTER_RACK_OPEN`, `TIMELINE_EFFECT_ADD`, `TIMELINE_CURVE_DRAG`, `TIMELINE_KNOB_DRAG`, `TIMELINE_CURVE_GLIDE`, `TIMELINE_CARD_MOVE`, `ENGINE_SETTING_APPLY`, `ENGINE_RACK_PROCESS` | generated names from `perf-catalogue.txt` (§8) |
| `PerfCounter` (extended) | `AUDIO_BROKEN_OUTPUT`, `AUDIO_OVERLOAD_NOTICES` | |

## 3. C++ structures (`engine/src`: `effects`, `transport`, `mixer`, `core`)

| Type | Shape | Notes |
|---|---|---|
| `EffectParams` | 24 `std::atomic<float>`, `enabled`, `version`, `generation` | 520 for the engine's life in `EffectPool`; written lock-free from any host thread |
| `Effect` (abstract) | `prepare`, `reset`, `process`, `apply`, `ringSeconds`, `readings` | subclasses `DistortionEffect`, `EqEffect`, `CompressorEffect`, `ReverbEffect`, `DelayEffect` |
| `Presence` | a 10 ms linear ramp with `target`, `value`, `atZero` | per slot and per rack |
| `SettingSmoother` | a one-pole toward a target, stepped every 32 frames across calls | per continuous setting |
| `IdleGate` | input silence counter against `ringSeconds() + 0.5 s`, a 20 ms fade | per slot |
| `Biquad` | coefficients and two `double` states per channel; cookbook factories; `interpolateTo(other, frames)` | header-only; replaces neither the tuner's nor the click's private filters |
| `DelayLine` | a ring of exactly its longest delay and two samples (not rounded up to a power of two since 2026-11-24: a delay holds 2.4 MB, not 4.2 MB) with linear-interpolated read and a cleared-from watermark | `reset()` is constant time; `prepare()` does not fill the ring, it puts every page in memory |
| `Oversampler` | two half-band stages up and down, latency `L` reported in frames | the distortion's |
| `EffectSlot` | the `Effect`, its `EffectParams*`, `Presence`, `IdleGate`, the last version applied | owned by `EffectPool` (host side: create, retire two blocks after the last use, free) |
| `RackTable` | per target `count` and eight slot numbers (65 targets) | a value; `TripleBuffer<RackTable>`; written under `EngineCore::effects_` |
| `EffectRack` | current order, pending order, the rack's `Presence`, `process(stereo, frames)`, `idle()`, `reset()` | 65 in `TransportRenderer` |
| `EffectLevelsRecord` / `tembra_effect_levels` | ABI contract | one `Seqlock` |
| `FlushDenormals` | a scope object | in `EngineCore::onRender` |
| `TrackStrip` (extended) | `processStereo(in, balanceLaw, out, frames)` beside `process` | the source's law after a stereo rack |
| `MasterBus` (extended) | `mix()` (the summed buffer) before `finish` | the master's rack runs between |
| `TransportRenderer` (extended) | the racks, the stereo pre-fader scratch, the per-track last law, the reset-on-next-play flag, the guard, `broken_output` | renderer rules 1–9 |
| `tembra_audio_health` (extended) | `broken_output`, `_reserved2` appended | `sizeof == 64` |
| `EngineCore` (extended) | `effects_` (a mutex of its own), `createEffect`, `destroyEffect`, `setRack`, the lock-free setters, `watchEffect`, `readEffects` | none takes `commands_`; closing the transport frees every effect |

## 4. Session and UI state (`:shared:ui`)

| Type | Fields |
|---|---|
| `EffectsEngineSync` (`ui.session`) | `handles: MutableMap<EffectId, Int>`, the values last sent per handle; `bind(project)`, `apply(before, after, edit)`, `afterArrangement(project)`, `restore(before, after)`, `unbind()` |
| `EffectTelemetry` (`fun interface`, `ui.session`) | `read(frameNanos: Long, into: EffectLevels)` once per distinct frame time |
| `ProjectSession` (extended) | `effectTelemetry`, `watchEffect(id): Int`, `unwatchEffect(slot)`, `overloadNoticeShown()`; `undo()` / `redo()` return `ProjectChange?`; the seven branches in `coalesces` and `applyToEngine` |
| `SessionState` (extended) | `effectsOverloaded: Boolean`; `historyStep: Int`, one more with every applied edit, undo and redo (amended 2026-11-23, the review's 6-1) |
| `RackUi` (`@Immutable`) | `target: RackTarget`, `title: String`, `on: Boolean`, `effects: ImmutableList<EffectUi>`, `canAdd: Boolean`, `canUndo`, `canRedo`, `tempo`, `signature` |
| `EffectUi` (`@Immutable`) | `id`, `index`, `type: EffectType?`, `name`, `caption` ("Default", a preset, "Custom"), `on`, `sounds` (its switch and the rack's), `open`, `settings: EffectSettings`, `selectedBand: Int?`, `watchSlot: Int`, `isFirst`, `isLast`, `presets: ImmutableList<String>` |
| `RackViewState` | `openCards: PersistentSet<EffectId>`, `selectedBands: PersistentMap<EffectId, Int>`, `scroll: Int` |
| `RackViewStore` (`@SingleIn(AppScope)`) | `projectId`, `states: MutableStateFlow<PersistentMap<RackTarget, RackViewState>>`; `state(projectId, target)`, `update(target, transform)` |
| `RackLayout` (`@Immutable`) | `columns: Int`, `singleOpen: Boolean`, `plotBeside: Boolean`; `from(width: Dp, height: Dp)` |
| `RackCallbacks` (data class of lambdas) | `onAdd(EffectType)`, `onRemove(EffectId)`, `onMove(EffectId, MoveDirection)`, `onEffectOn(EffectId, Boolean)`, `onRackOn(Boolean)`, `onAdjust(EffectId, EffectSettings)`, `onChoose(EffectId, EffectSettings)`, `onSettled()`, `onStepSettled()`, `onPreset(EffectId, String)`, `onReset(EffectId)`, `onToggleCard(EffectId)`, `onSelectBand(EffectId, Int)`, `onUndo()`, `onRedo()`, `onHeld(Boolean)`; `None` |
| `RackMessage` (sealed interface) | `Removed(name)` with an undo action that is the removal's alone: `passed` returns when another step becomes the project's latest, the snackbar takes the message down then, and the action does nothing afterwards (amended 2026-11-23); `Undone(ProjectChange)`, `Redone(ProjectChange)`, `Overloaded` |
| `TrackSettingsUiState` (extended) | `rack: RackUi`, `showSection: Int` (a token: the section is brought into view when it changes) |
| `TrackSettingsKey` (extended) | `section: SettingsSection = Top` (`Top`, `Effects`) |
| `MasterEffectsKey` (data object, `NavKey`) | |
| `MasterEffectsUiState` (`@Immutable`) | `rack: RackUi`, `transport: TransportUiState` |
| `ShellUiState` (changed) | `nested: NavKey?` in place of `trackSettings` |
| `TimelineCallbacks` (extended) | `onTrackEffects(TrackId)`, `onMasterEffects()` |
| `TrackUi`, `StripUi` (extended) | `effectCount: Int` |
| `MasterUi` (extended) | `effects: Int`, `effectsSounding: Boolean` |
| `TimelineViewState` (extended) | `expandedSection: Int` (the inline row's token) |
| `WindowCapabilities` (extended) | `fun openMasterEffects()` |
| `EffectLevelMirror` | `reduction: MutableState<Float>`, `input: MutableState<Float>`, refreshed at 10 Hz | 
| `DeveloperView` (extended) | `CurveGallery("curve-gallery")` |

`audio.tembra.ui.curve`: `PlotTransform`, `CurvePath`, `CurveGlide`, `CurveHandle` (curve
contract §B). `audio.tembra.ui.designsystem`: `Knob`, `KnobDefaults`, `KnobOrigin`.

## 5. Layout rules (`RackLayout`)

The table of the UI contract. The section's width decides the columns (two from 840 dp) and
whether one card or any number may be open (one under 600 dp); a window under 480 dp tall
keeps one card open with its plot beside its knobs. The master strip's button takes the
strip's existing 36 dp spacer row in every form.

## 6. Tokens and icons

No colour or type token is added (UI contract, Design conformance). Six glyphs are fetched:
`bolt`, `equalizer`, `compress`, `waves`, `repeat`, `power_settings_new`. Copy lives in
`EffectsCopy`.

## 7. Preferences and per-project view state

No preference. `RackViewState` lives for the open project only (FR-007). The settings' key
carries which section to show; nothing of it is saved.

## 8. Performance names (`perf-catalogue.txt`)

Sections: `timeline.rackOpen`, `timeline.masterRackOpen`, `timeline.effectAdd`,
`timeline.curveDrag` (animation), `timeline.knobDrag` (animation), `timeline.curveGlide`
(animation), `timeline.cardMove`, `engine.settingApply`, `engine.rackProcess`. Counters:
`audio.brokenOutput`, `audio.overloadNotices`. Anchors: the twenty-three of the perf
contract. Journey: `effects` (new, two phases).

## 9. State transitions

- **Card**: `collapsed —tap header / added→ open`; `open —tap header→ collapsed`; where one
  may be open, opening one collapses the other.
- **Effect in the engine**: `absent —create→ unracked —rack→ ramping in (10 ms) → sounding`;
  `sounding —switch off / leaves or moves in a new rack→ ramping out (10 ms) → skipped`;
  `skipped —switch on→ reset → ramping in`; `sounding —silence for ring + 0.5 s→ idle (zeros,
  skipped) —sound→ sounding`; `unracked —destroy→ retired —two blocks→ freed`.
- **Rack in the engine**: `current order —new table→ leaving and moved effects ramp out →
  order adopted → entering and moved ramp in` (at most 20 ms).
- **Glide**: `at rest —jump→ gliding(from the frame on screen, to the new frame) —end→ at
  rest`; `gliding —jump→ gliding (from the frame then on screen)`; any change while a control
  of the card is held, or under reduce motion: `snap`.
- **Edit group**: `press on a knob or handle → adjustments coalesce into one snapshot →
  release closes the group`; `key or wheel step → coalesces → 500 ms without a step closes
  it`; every other edit is its own snapshot.
- **Transport and racks**: `playing —pause→ frozen (not processed)`; `frozen —play→ playing
  (rings continue)`; `frozen —seek→ reset pending —play→ playing from clean racks`;
  `playing —seek→ playing (rings die away)`.
- **Overload**: `clear —three under-runs within ten seconds while an effect sounds→
  overloaded —a screen shows the notice→ shown` (until another project opens).
