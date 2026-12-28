# Contract: what a curve's value is, and how exactly it is heard

The one definition that the lane, the controls, the recorder (Kotlin), the engine (C++) and the
oracle (Python) share, the laws of travel, what the listener hears at every kind of change, and the
tolerances the tests hold. Spec FR-027, FR-033, FR-034, FR-040 to FR-042, FR-045 to FR-052, SC-003
to SC-005, SC-011; research R3, R4, R10 to R12, R17, R32. The calls and the renderer's rules:
[engine-c-abi-v13.md](engine-c-abi-v13.md).

## 1. The value of a curve at a place

A curve is its points `(b₀, v₀) … (bₙ, vₙ)` in order of place, each with the bend of the stretch
that follows it (none is straight), and its setting's scale with `travelOf` and `valueAt`. For a
place `b`:

1. `b < b₀`: the value is `v₀`. `b ≥ bₙ`: the value is `vₙ`.
2. Otherwise `i` is the last point with `bᵢ ≤ b`. If `b = bᵢ` the value is `vᵢ`. Of two points at
   one place the later one is `i`: the sudden change belongs to its place.
3. Otherwise, with `p = (b − bᵢ) / (bᵢ₊₁ − bᵢ)` and the bend `(x, y)` of stretch `i` (`(0.5, 0.5)`
   when it has none):

```text
t = p / (x + sqrt(x² + (1 − 2x)·p))
s = 2·(1 − t)·t·y + t²
u = uᵢ + (uᵢ₊₁ − uᵢ)·s          with u = travelOf(v)
value = valueAt(u)
```

4. If `vᵢ = vᵢ₊₁` the value is `vᵢ` for the whole stretch, whatever the bend.

`valueBefore(b)` is the same, except that at a sudden change it is the earlier point's value.

Properties the tests hold: the value never leaves the range between `vᵢ` and `vᵢ₊₁`; it never turns
back within a stretch; it is continuous except at a sudden change; a value at rest is the stored
number and never one that went through the travel and back.

## 2. The laws of travel

| Law | `valueAt(u)` | `travelOf(v)` | Used by |
|---|---|---|---|
| `Linear` | `low + u·(high − low)` | `(v − low) / (high − low)` | Pan, master volume, every linear effect setting |
| `Logarithmic` | `low·(high / low)^u` | `ln(v / low) / ln(high / low)` | Frequencies, times, an equaliser's width |
| `RatioCubic` | `low + u³·(high − low)` | `cbrt((v − low) / (high − low))` | A compressor's ratio |
| `Fader` | 012's taper: straight lines in dB between the knots (travel 1 at +6 dB, 0.7 at 0, 0.5 at −12, 0.2 at −40, 0.02 at −60), silence below 0.02 | its inverse | A track's volume |

In the document a volume point is in dB. For the engine the mapper gives it as a linear gain, and
the engine's `FADER` law answers a linear gain: `10^(dB / 20)` of the taper's dB, and 0 below
travel 0.02. The other laws answer in the unit their `low` and `high` are in.

A straight stretch therefore sounds as the control moved at an even speed (FR-045): a volume fade
is even in the fader's throw, a frequency sweep even in octaves.

## 3. Splitting and bending (the toolkit's `Bend`)

For a stretch with bend `(x, y)` cut at the fraction `p` (with `t` and `s` of §1):

```text
left  = ( t·x / p,                          t·y / s )
right = ( ((1 − t)·x + t − p) / (1 − p),    ((1 − t)·y + t − s) / (1 − s) )
```

A part without length or without height is straight. Both parts are bends in 0…1, and the two parts
give the same value at every place as the whole did (to 10⁻⁴ of the travel): this is what makes a
tapped point silent (FR-019) and a pass's cut exact (FR-034).

The bend handle stands on the curve at `p = 0.5`. Moved to the fraction `m` of the stretch's height
it sets `y = (m − t₀²) / (2·(1 − t₀)·t₀)`, held in 0…1, with `t₀` the `t` of `p = 0.5`; `x` is
kept. A double tap removes the bend. A bend survives its points being moved and is dropped from the
stretch a removed point leaves (FR-027).

## 4. What is heard

| Event | What the listener hears | Bound |
|---|---|---|
| A stretch that moves | The setting passes every value where the lane draws it | Within 1 ms (FR-046): exact at every 32-frame step boundary for a strip and the master; within one control period (0.67 ms) for an effect |
| A sudden change | It begins at its place and is complete without a click, as the same change by hand is | Begins on its sample (strip, master) or within 0.67 ms (effect); complete in 10 ms on a strip and the master, within 2 % of its way in 20 ms on an effect's setting, whose smoother goes there as under a hand (FR-047's 20 ms); no step larger than a hand's (SC-005) |
| A delay's time, a reverb's pre-delay | 013's 60 ms glide towards the curve's value, as under a hand | FR-047's exception |
| Play from a stopped playhead | Every setting has its curve's value from the first sample, also inside a ramp | SC-005: within 0.5 dB in the first 10 ms |
| A seek while playing, the wrap of the repeat | Every sounding setting reaches the new place's value as after a sudden change (10 ms; an effect's setting within 2 % in 20 ms) without a click; one that was silent has it at once | FR-048 |
| Stopped | The monitored input and pad taps sound with the values the controls show | FR-040 |
| Automation switched off, a curve cleared, a hand taking over | The setting goes from the curve's value to its plain value as a hand's change does (10 ms; an effect's setting within 2 % in 20 ms); they are the same value unless a hand moved it | FR-041, FR-042, FR-044 |
| Automation switched on | The setting reaches the curve as after a sudden change (10 ms; an effect's setting within 2 % in 20 ms) | FR-042's 50 ms |
| A point dragged while the project plays | The curve under the playhead is the new one from the next block; a change of value arrives as after a sudden change (10 ms; an effect's setting within 2 % in 20 ms) | FR-029 |
| A curve on a muted track, a switched-off effect or rack | Nothing, and the right value at once when the sound returns | FR-050 |
| A tempo change | Every point stays on its beat | FR-049, SC-011 |
| A flat curve | The same as the plain setting at that value, bit for bit, at the same cost | FR-052 |
| Any block size, either platform | The same: a strip's output does not depend on the block size at all; an effect's is within 013's bound | FR-051, SC-003: platforms within 0.1 dB |

The app never skips, thins or switches off automation to save work (FR-052); when the device cannot
keep up, 013's notice says so.

## 5. Three implementations, one oracle

| Where | Code | Held by |
|---|---|---|
| Kotlin | `core.curve.Bend`, `core.automation.AutomationCurve.valueAt`, the scales | `AutomationFixturesTest` (`commonTest`) |
| C++ | `engine/src/automation/curve_eval.h`, `travel_laws.h` | `automation_eval_test.cpp` |
| Python | `tools/automation_oracle.py` (written in double precision, from §1 to §3 alone) | `tools/tests/test_automation_oracle.py` |

`python3 tools/make-automation-fixtures.py` (from `app/`) writes
`engine/tests/fixtures/automation_fixtures.h` and
`shared/core/src/commonTest/kotlin/audio/tembra/core/automation/AutomationFixtures.kt`; `--check`
writes nothing and exits 1 when either is stale, and `python3 -m unittest discover -s tools/tests`,
which CI runs, includes that check. After a change to the oracle, a law, a scale's range or the
evaluation, run the generator and commit both files.

The fixtures hold, for each of the four laws: straight stretches, eleven bends (the corners, the
edges' middles, the handle's two ends, straight), a sudden change, the two ends, a stretch between
equal values, 33 places per stretch; and for `Bend`: splits at nine fractions and the handle at
seven heights.

| Comparison | Tolerance |
|---|---|
| Kotlin or C++ against the oracle, in travel | 10⁻⁴ (the toolkit's figure) |
| A value at rest | Bit for bit the stored number |
| A split's two parts against the whole | 10⁻⁴ of the travel |
| The lane's drawn line against `valueAt`, in pixels | Half a pixel at any zoom (the drawn segment is the evaluated one; a test samples it) |

## 6. A recorded move

| Quantity | Rule | Bound |
|---|---|---|
| The place of a move | The place the engine is rendering when it takes the value: the last block's frame plus the frames since that block's time, through the tempo map | One block: within SC-004's 20 ms for blocks up to 960 frames, and one block where a device's block is longer, as SC-004 says |
| The value of a move | The control's own value, which the engine applies as it applies a hand's | Exact |
| Thinning (`ThinPoints.within`) | Kept points are recorded samples; between two kept points no dropped sample is further from the straight line than 0.009 of the travel | SC-004: within 1 % of the travel |
| Points per bar | At most sixteen; a bar that keeps more is thinned with a doubled tolerance until it fits | SC-004, which lets this bound win over the 1 % where both cannot hold |
| A steady two-bar sweep | Two to eight points | SC-004 |
| The return (FR-033) | A straight stretch from the released value to the old curve's value a sixteenth note later, when the old curve has points after the release; else the released value holds | Exact |

## 7. On devices

`tools/measure-automation.py` reads loopback recordings of the measurement project of quickstart
§14, which is made by hand from the sine that the tool's own `--tone tone.wav` writes (two bars at
120 BPM, four seconds, of 440 Hz at −12 dBFS, the same bytes on every run): `--ramp ramp.wav
--from-db 0 --to-db -24 --bars 2 --bpm 120` compares the level along a fade with the expected curve
(SC-003: within 0.5 dB); `--step step.wav --bpm 120` gives the time from a clip's first sample to a
sudden change placed a beat later, against that beat's length (SC-005: within 1 ms; both events are
in the same recording, so the device's latency does not enter); `--zipper sweep.wav --hz 440` gives
the largest step in the level of a tone under a moving volume. Its synthetic-file tests run with
the tools' unit tests.
