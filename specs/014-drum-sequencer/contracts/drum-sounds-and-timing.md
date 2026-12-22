# Contract: drum sounds and timing

What the four kits are, how they are made and checked, and what "in time" means for a hit, a
tap and a passage of the repeat, with the proof of each. Spec FR-026, FR-041, FR-044 to FR-057,
SC-004 to SC-006, SC-008, SC-011; research R6 to R12, R25. The engine's functions and rules:
[engine-c-abi-v12.md](engine-c-abi-v12.md). Paths are relative to `app/`.

## 1. The kits' files

| Rule | Value |
|---|---|
| Place | `shared/ui/src/commonMain/composeResources/files/kits/<kit>/<sound>.wav`; `<kit>` is `studio`, `vintage`, `electro`, `lofi`; `<sound>` is `kick`, `snare`, `clap`, `closedHat`, `openHat`, `lowTom`, `highTom`, `crash` (the wire names) |
| Format | PCM WAV, 48 000 Hz, mono, 16 bit |
| Onset | The first sample above −40 dBFS lies within the first 48 samples (1 ms): a hit's frame is its attack |
| End | The last 5 ms fade to digital silence; no DC offset above −60 dBFS |
| Peak | Between −6 and −1 dBFS |
| Length, at most | Kick 0.6 s, snare 0.5 s, clap 0.5 s, closed hat 0.2 s, open hat 0.8 s, each tom 0.7 s, crash 1.8 s: 5.8 s and 557 kB a kit |
| Budget | All 32 files together at most 2.6 MB on disk (FR-049 allows 3 MB of download) |
| Loudness | One reference bar (kick on beats 1 and 3, snare on 2 and 4, closed hat on every second step, all Normal, 120 BPM) mixed by the tool: the four kits' RMS levels lie within 3 dB of each other (FR-049) |
| Open and closed hat | The same instrument in each kit: an open hat stopped by the closed one must sound like one cymbal |

## 2. Origin and the manifest

`tools/make-drum-kits.py` writes the 32 files and `tools/kits/manifest.json`. It is run by hand
(`uv run --with numpy --with soundfile tools/make-drum-kits.py`), its output is committed, and
it is deterministic: fixed seeds, pinned sources, so a second run writes the same bytes.

| Kit | Origin | Licence |
|---|---|---|
| Vintage | Synthesised by the tool (analogue recipes: resonators, enveloped noise, six detuned squares for the metal) | The project's own work |
| Electro | Synthesised by the tool (the same generators, harder and shorter) | The project's own work |
| Studio | Recordings from Virtuosity Drums and, for the clap, `body_percussion`, both in `github.com/sfzinstruments`, each file pinned by commit and SHA-256; trimmed, faded and levelled by the tool | CC0 1.0 |
| Lo-Fi | Derived by the tool from the Studio sounds (band-limited, saturated, slowed a little, a noise floor) | Own work on CC0 material |

Manifest entry, one per sound: `kit`, `sound`, `file`, `sha256`, `origin` (`synthesised`,
`recorded` or `derived`), `licence` (`own work` or `CC0-1.0`), and for a recorded or derived
sound `source` (`repository`, `commit`, `path`, `sha256`). No sound is taken from another
maker's machine or product, and no kit is named after one (FR-044, FR-049).

`THIRD_PARTY_LICENSES.md` gains a section "Bundled sounds" with one row per kit (origin,
licence, the sources' repositories) that points to the manifest for the per-sound record
(SC-011).

`tools/tests/test_drum_kits.py` (standard library; in CI with the other tool tests) holds every
row of §1 on the committed files, that the manifest names exactly the 32 files with matching
checksums, and that every entry has an origin and a licence. `--check` on the tool writes
nothing and exits 1 when a synthesised file differs from what it would write.

## 3. Loading

- `DrumKitSource` (`:shared:data`, an interface as `DemoAudioSource` is) gives the bytes of one
  sound; `ComposeDrumKitSource` (`:shared:ui`) reads them with `Res.readBytes`.
- `DrumsEngineSync` loads all 32 through `loadDrumSound` once, at the first of: a project with
  a drum track opens, Pads comes on show with a project open, the first drum track is added.
  Until the last call returns `SessionState.kitsReady` is false; `play()` of a project with a
  drum track waits for the running load to end (a project without one never waits), and taps
  and auditions are not sent, so they are silent and nothing is counted late (FR-049). The load
  has to finish within 1 second on the reference devices; its duration is logged and recorded
  in `evidence/kit-load.md`. A project without drums loads nothing until Pads is opened
  (SC-012: its startup, its opening and its playback pay nothing).
- The engine keeps the kits for its own life: about 4 MB of floats at 48 kHz, and as much
  again for a transport that opens at another rate (ABI contract). A failed load is reported
  once and leaves the sound silent and its hits counted as late.

## 4. Levels, voices, settings

| Rule | Value | Proof |
|---|---|---|
| Accent, Normal, Soft | 0 dB, −4 dB, −12 dB of the sound's level, each within 0.5 dB (FR-026) | `drum_voices_test`: RMS of the rendered hit against the sample |
| A sound's level | Silence to +6 dB, applied within 20 ms without a click (a 10 ms ramp) | `drum_voices_test` |
| Mute and solo of a sound | Within 20 ms, without a click; a tap is heard even when the sound is muted | `drum_voices_test`, `drum_trigger_test` |
| Re-hit | The ringing instance is released in 3 ms (raised cosine) while the new one starts: no click, no doubling | `drum_voices_test`: the largest sample-to-sample step stays below the release's own |
| Hats | A Closed Hat releases the Open Hat of its track in 3 ms; nothing else cuts anything | `drum_voices_test` |
| Through the track | Rack, gain, pan (the constant-power law of a mono source), mute, solo, meters, master: the mono-clip path | `drum_trigger_test`, the existing strip and rack tests |
| Pause | Silent within 10 ms; nothing rings on after resume or a seek (FR-052) | `drum_voices_test` |
| Kit change | Heard from the next hit, at most one block later; a ringing sound ends as it began (FR-045) | `drum_voices_test`; `pads.kitChange` in sessions |

## 5. Where a hit lies

With the tempo `T` in beats a minute at 48 000 frames a second, a clip at `start`, with
`offsetBars`, in a signature with `beatsPerBar` and `beatsPerStep`:

```text
beat(r, bar, step) = start − offsetBars × beatsPerBar + r × bars × beatsPerBar
                     + bar × beatsPerBar + step × beatsPerStep + swingDelay(step)
swingDelay(step)   = swing / 100 × beatsPerStep / 3     for step = 1, 3, 5, …   (0 otherwise)
frame              = llround(beat × 48 000 × 60 / T)
```

Swing at 4/4 and 120 BPM (a step is 125 ms): 0 % puts the second step at 125.0 ms, 50 % at
145.8 ms, 100 % at 166.7 ms, two thirds of the way from the first step to the third.

| Guarantee | Bound | Proof |
|---|---|---|
| A hit begins at its frame | Exact in the engine's output (0 frames) | `drum_scheduler_test` at three block sizes, four tempos, four swings, six signatures |
| No drift | The frame is a closed form of the beat; nothing accumulates | `drum_scheduler_test`: ten minutes, the last hit against the closed form |
| The same on both platforms | The same source, double precision, no contraction: equal frames | `drum_scheduler_test` in `engineHostTest` for the arithmetic; one recording per platform held against the other with `--compare` (quickstart §14) for the devices |
| A tempo change | Followed from the block that takes the new tempo map, as the click (009 FR-036) | `drum_scheduler_test` |
| An edit | Sounds from the next block: at most one block plus the triple buffer's hand-over, far inside 50 ms (FR-041) | `drums_abi_test` (ABI rule 12: a hit added behind the rendered position waits for the next pass, one ahead sounds at its frame); `engine.editToSound` in sessions |
| A tap | Starts at the next block's first frame; heard after one block and the output latency (FR-046: 80 ms on the reference devices) | `drum_trigger_test`; `engine.padToSound` plus the reported latency; one recording per reference device |

## 6. The repeat

| Guarantee | Bound | Proof |
|---|---|---|
| The span | The repetition the playhead is in, cut by the clip (FR-054) | `repeat_span_test`; `RepeatSpan` in `core.drums` holds the same cases for the UI in `commonTest` |
| A passage | The first hit of a pass begins exactly one span after the first hit of the pass before (0 frames in the engine's output) | `repeat_wrap_test`, 500 passes |
| Other tracks | The same audio on every pass, outside a fade-out and a fade-in of 5 ms each (FR-056: within 10 ms). Plain clips: sample for sample the unwrapped render. Clips that follow the tempo: every pass after the first is sample for sample the render that starts at the span's start (a stretcher's output depends on where its run began), with no discontinuity where a head ends (ABI rule 15) | `repeat_wrap_test` |
| A clip that begins inside the span | Sounds on every pass: it is asked for at the wrap and read before it sounds; not counted | `repeat_wrap_test` |
| A span under 480 frames (10 ms) | Never wraps, so a block's wraps are bounded (ABI rule 13) | `repeat_span_test`, `repeat_wrap_test` |
| Ringing sounds | Drum voices and rack tails ring across the wrap | `repeat_wrap_test` with a reverb and a crash |
| The click | Keeps to the bars: re-anchored in the block of the wrap | `repeat_wrap_test` |
| The position | The readout and the playhead show the audible position through the wrap | `repeat_heads_test` on the record; `PlayheadOverlay` and the Pads marks in `uiTest` with a scripted wrap |
| Loop on, off, leaving Pads | No gap: without a rule the stream is linear, and nothing has to be undone (FR-057) | `repeat_heads_test` |
| Loop on close to a span's end | The repeat begins at the first span end at which the heads are ready: one repetition later when Loop comes less than the build time before the end. The build time is under 200 ms on the reference devices and recorded in `evidence/head-build.md` (FR-057) | `repeat_heads_test`; measured on the reference devices with plain and stretched clips |
| The pattern on show changes | The jump to the new clip's start is made at the first span end at which its heads are ready; the armed rule wraps exactly until then (FR-055, FR-057) | `repeat_heads_test` |
| The clip is shortened or moved from under the playhead | The same jump, to the clip's start: the span that is sounding ends first, once more when the heads are not ready (FR-055, FR-057) | `repeat_heads_test` |
| Pause and Play | Pause disarms and keeps the rule; Play builds the heads before the clock starts, so the first span end wraps | `repeat_heads_test` |
| The pattern's length, a beat of another length, the clip's length or start changes | The new rule is the rule once its heads are ready, without a jump: in the next block when the span's start stays, otherwise after the build time; the armed rule wraps exactly until then, so no such change costs a passage (FR-057) | `repeat_heads_test`: 100 replacements at random distances from the span's end, `inexact_passages` 0 |
| An edit to a pattern | Nothing to prepare: the heads hold the other tracks' audio, which the edit does not touch | `repeat_wrap_test` with a table published on every pass |
| A wrap within 200 ms after the callback took a seek, a new tempo or a new arrangement (an undo that moves another track's clip) | The wrap is made on time and the drums and the click are exact; the tracks that action itself interrupted come in when their audio is read; the passage is not counted (FR-056, ABI rule 15) | `repeat_heads_test` |
| Every other passage | Exact; a wrap at which a source needed within `kFifoFrames` (341 ms) of the span's start has no matching entry is counted in `inexact_passages`, whose gate is 0 | `repeat_wrap_test`, `repeat_heads_test`; the `pads` journey's counter |

## 7. Measuring on a device

`tools/measure-drum-timing.py` (standard library; its synthetic-file tests are
`tools/tests/test_measure_drum_timing.py`):

```text
measure-drum-timing.py recording.wav --bpm 120 --signature 4/4 --steps "x...x...x...x..."
                       [--bars 1] [--swing 0] [--passes N] [--with-click] [--tone 440]
                       [--within 1.0] [--json]
measure-drum-timing.py --compare android.json ios.json [--within 1.0]
measure-drum-timing.py --taps taps.wav [--within 80] [--json]
```

- It finds the onsets, fits the recorder's clock to the expected grid (a straight line; the
  slope is printed in parts per million and is the recorder's, not the app's), and reports the
  hits found and expected, the missing and the extra ones, the largest residual in
  milliseconds and the difference between the first and the last pass.
- `--with-click` separates the kick (below 200 Hz) from the click (above 1.5 kHz) in one
  recording and reports each kick against its click, which share the device's clock: this is
  SC-004's "no later against the click than the first".
- `--tone` checks a steady tone on an audio track for dropouts at the wraps: a dip longer than
  10 ms is a failure (SC-005).
- `--compare` holds two `--json` results against each other step by step (SC-004's 1 ms between
  platforms).
- `--taps` pairs each finger tap picked up by a microphone at the screen with the sound that
  follows it and reports the intervals and how many lie within the bound (SC-006, a check for
  the owner; the sections are the evidence in sessions).
- Exit status 0 within the bound, 1 outside it, 2 for a file it cannot read or a pattern it
  cannot find.
