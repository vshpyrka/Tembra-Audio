# Contract: the five effects — settings, sound, curves, presets and the oracle

What each effect does to the sound, how each stored setting maps to it, what each plot draws,
and how the three implementations of the same mathematics (the engine's sound in C++, the
plot in Kotlin, the oracle in Python) are held together. Spec FR-021 to FR-037, FR-050 to
FR-055, FR-061; SC-002, SC-003, SC-006, SC-008. Research R5, R8 to R14, R19.

## Rules common to every effect (engine)

| Rule | Value |
|---|---|
| Format | the transport's rate (48 kHz preferred, the device's rate wins: every time below is converted with it in `prepare()`), 32-bit float, two channels in and out; a mono source is duplicated at the rack's entry and the strip keeps the source's own pan law (R5) |
| Memory | every buffer is allocated by `prepare()` on the control thread; `process()` allocates nothing, takes no lock, calls no trace (the poison list) |
| Presence | each effect has a presence ramp `p` (linear, 10 ms): `out = in + p·(fx(in) − in)`; off, removed and moved effects ramp to 0 first; at `p == 0` the effect is skipped and, when it next turns on, starts from `reset()` (FR-033, FR-051). While an effect whose lines hold the sound (the reverb, the delay) comes in from zero, or its rack does, what it hears comes in with it: with `r` the highest presence since it started (its own times the rack's), `fx(in)` above is `fx(r·in) / r` until `r` reaches 1; every other effect hears the whole sound throughout. *(Amended 2026-11-18 during implementation: a delay that started from `reset()` in the middle of a sound heard it begin in the middle of a wave and gave that jump back one echo later at full presence, 0.07 of full scale in one sample for a −12 dB tone; `effect_presence_test` found it.)* |
| Rack switch | one more 10 ms ramp over the whole rack; at 0 the rack is skipped (FR-013, FR-056) |
| Settings | continuous settings are smoothed toward their target (one-pole, 5 ms, evaluated every 32 frames; filter coefficients are interpolated linearly, which stays stable because stable biquads form a convex set); choices (character, band type, slope, ping-pong) cross-fade over 10 ms inside the effect (FR-050, FR-051) |
| Latency | zero, except Distortion while it is on: `L` frames of its oversampling filters, an integer, at most 12 at 48 kHz (0.25 ms); its dry path is delayed by the same `L` (FR-052, SC-006) |
| Idle gate | an effect with memory watches its input: after silence for its ring time plus 0.5 s it fades 20 ms to exact zeros, calls `reset()` and is skipped until sound returns (FR-055, SC-008) |
| Numbers | flush-to-zero and denormals-are-zero are set for the callback (R13); filter state in `double`; every setter clamps to the range below; a value that is not a number is refused at the ABI |
| Segments | `process()` accepts any frame count from 1 to 4096 (the renderer cuts blocks at clip edges); control-rate work counts frames across calls |
| Pause and jumps | a paused transport does not process racks (state frozen), except the armed track's and the master's while the input is monitored; a seek while paused resets every rack; a seek while playing does not (FR-053) |

## Settings: stored value, range, default, parameter index

The parameter index is the position in the effect's atomic block (ABI contract). "Law" is how
the knob's travel (0…1) maps to the value; the document stores the value, never the travel.

**Distortion** (`kind 1`)

| # | Setting | Range | Default | Law |
|---|---|---|---|---|
| 0 | character | 0 Tube, 1 Tape, 2 Clip | Tube | choice |
| 1 | drive | 0…1 (shown 0–100 %) | 0.35 | linear |
| 2 | tone | 500…20 000 Hz | 8 000 | logarithmic |
| 3 | mix | 0…1 | 1 | linear |
| 4 | output | −24…+12 dB | 0 | linear in dB |

**Parametric EQ** (`kind 2`), band `b` = 0…3, index `6·b + n`

| n | Setting | Range | Default (bands 1–4) | Law |
|---|---|---|---|---|
| 0 | on | 0, 1 | 1 | choice |
| 1 | type | 0 Low cut, 1 Low shelf, 2 Bell, 3 Notch, 4 High shelf, 5 High cut | Low shelf, Bell, Bell, High shelf | choice |
| 2 | frequency | 20…20 000 Hz | 100, 400, 2 500, 8 000 | logarithmic |
| 3 | gain | −18…+18 dB | 0 | linear in dB |
| 4 | width (Q) | 0.3…12 | 1 | logarithmic |
| 5 | slope | 0 = 12 dB/oct, 1 = 24 dB/oct | 0 | choice |

**Compressor** (`kind 3`)

| # | Setting | Range | Default | Law |
|---|---|---|---|---|
| 0 | threshold | −60…0 dB | −18 | linear in dB |
| 1 | ratio | 1…20 | 4 | `1 + 19·u³` (fine at the low end) |
| 2 | attack | 0.1…200 ms | 10 | logarithmic |
| 3 | release | 10…2 000 ms | 150 | logarithmic |
| 4 | knee | 0…24 dB | 6 | linear |
| 5 | make-up | 0…+24 dB | 0 | linear in dB |

**Reverb** (`kind 4`)

| # | Setting | Range | Default | Law |
|---|---|---|---|---|
| 0 | decay | 0.2…10 s | 1.8 | logarithmic |
| 1 | pre-delay | 0…200 ms | 20 | linear |
| 2 | damping | 0…1 | 0.4 | linear |
| 3 | mix | 0…1 | 0.25 | linear |

**Delay** (`kind 5`)

| # | Setting | Range | Default | Law |
|---|---|---|---|---|
| 0 | sync | 0, 1 | 1 | choice |
| 1 | time (free) | 1…2 000 ms | 350 | logarithmic |
| 2 | time (in time) | a note value in the document; beats at the engine | 1/4 | ten steps |
| 3 | feedback | 0…0.95 | 0.35 | linear |
| 4 | damping | 0…1 | 0.3 | linear |
| 5 | ping-pong | 0, 1 | 0 | choice |
| 6 | mix | 0…1 | 0.3 | linear |

Note values in quarter notes: 1/2 = 2, 1/4 = 1, 1/8 = 0.5, 1/16 = 0.25, dotted 1/4 = 1.5,
dotted 1/8 = 0.75, dotted 1/16 = 0.375, triplet 1/4 = 2/3, triplet 1/8 = 1/3, triplet
1/16 = 1/6. Kotlin sends the value in the project's beats (a quarter note is two beats when
the signature counts eighths, as `GridSize.beatsOf` does); the engine multiplies by its own
frames per beat every block, so a tempo change needs no call (Principle V). The longest case,
1/2 in a signature of eighths at 40 BPM, is 6 s: the lines hold 6.2 s.

## Sound (engine) and curve (plot): one mathematics each

Plot coordinates are the unit square: `x` from the left edge 0 to the right edge 1, `y` from
the bottom 0 to the top 1. `Q` curves are exact quadratic Bézier segments; "through points"
means the toolkit's through-points builder (curve contract).

### Distortion

- **Shaper.** `s = min(1, drive / 0.25)`, `g = 10^(30·drive/20)`. The unit saturator for
  `u ≥ 0` with softness `w`: `Qs(u, w) = u` for `u ≤ 1 − w`; `u − (u − 1 + w)² / (4w)` for
  `1 − w < u < 1 + w`; `1` above; `w = 0` is `min(u, 1)`. With a ceiling `c` per side:
  `S(u) = c⁺·Qs(u/c⁺, w⁺)` for `u ≥ 0`, `−c⁻·Qs(−u/c⁻, w⁻)` below.

  | Character | `c⁺` | `c⁻` | `w⁺` | `w⁻` |
  |---|---|---|---|---|
  | Tube | `1 − 0.3·s` | 1 | `s` | `0.5·s` |
  | Tape | 1 | 1 | `s` | `s` |
  | Clip | 1 | 1 | 0 | 0 |

- **Level.** `k = 0.25·(1 − 0.05·s) / ((S(0.25·g) − S(−0.25·g)) / 2)`; the shaped sample is
  `k·S(g·x)`. A −12 dB tone keeps its peak-to-peak, so its level moves by −0.45 to +2.3 dB
  over the whole Drive range for every character (FR-023). At `drive = 0` the shaper is
  skipped (the sound is the input, delayed by `L`). *(Amended 2026-11-15 during
  implementation: the earlier `max` of the two sides and factor 0.06 dropped a lopsided Tube
  tone by 1.3 dB, outside FR-023's test bound; the oracle found it.)*
- **Path.** in → 4× up (two half-band linear-phase stages) → shaper → down → DC blocker
  (20 Hz, Tube only) → Tone (second-order Butterworth low-pass; identity at 20 kHz) → mix
  with the dry input delayed by `L` → Output gain.
- **Curve.** `x = (in + 1)/2`, `y = (out + 1)/2` for `in` in −1…1 with
  `out = (1 − mix)·in + mix·k·S(g·in)`: per side a line, one `Q` knee and a flat top (or the
  two lines of Clip), exact. Behind it the dashed diagonal and the centre mark.
- **Handle.** `drive` at `in = 0.7`: the handle sits on the curve there, wherever the curve
  passes. A vertical drag sets `drive` by the finger's travel: the plot's unit height is the
  whole range, counted from the Drive held when the handle was taken, held at 0 and at 1;
  down is more Drive, the way the shoulder goes
  (`DistortionPlot.drag(settings, handle, pressedDrive, pressedY, y)`). Keys, the wheel, the
  pages and Home are steps of the setting, as before. *(Amended 2026-11-24, T182, the owner's
  session: until then the drag set `drive` by bisection on the curve's height at the handle.
  That height stops falling where the −12 dB sample the level is held at has met the ceiling
  on both sides, at Drive 52 % for Tube, 60 % for Tape and 40 % for Clip, so the handle could
  set no Drive beyond it; the travel has no such stop. The handle's limit is its vertical
  line, no longer a box: the travel is read beyond the plot's edges too.)*
- **Live** *(added 2026-11-24, T181; FR-075).* The engine publishes, for a watched
  distortion, the block's input peak (reduction 0; ABI contract). The plot lights the part of
  its curve the wave reaches: with `p = 10^(peak/20)`, at most 1, the curve between
  `x = (1 − p)/2` and `x = (1 + p)/2` (`DistortionPlot.reachStart`, `reachEnd`), cut from the
  curve on screen with the toolkit's `slice`. The peak rises at once and falls 20 dB a
  second; under −60 dB nothing is lit.

### Parametric EQ

- **Filters.** One or two biquads per band in transposed direct form II, coefficients from
  the Audio EQ Cookbook (R. Bristow-Johnson): peaking (Bell), notch, low and high shelf at
  shelf slope 1, and Butterworth low and high pass: one section at `Q = 0.7071` for
  12 dB/oct, two at `Q = 0.5412` and `1.3066` for 24 dB/oct. A Bell or shelf at 0 dB and a
  band that is off are skipped.
- **Curve.** `x = log10(f / 20) / 3`, `y = (dB + 18) / 36`. The level is the product of the
  bands' magnitudes computed from the same coefficients:
  `|H|² = (b0² + b1² + b2² + 2(b0b1 + b1b2)·cos ω + 2·b0b2·cos 2ω) / (1 + a1² + a2² + 2(a1 + a1a2)·cos ω + 2·a2·cos 2ω)`,
  sampled at 241 frequencies (24 per octave) plus each band's own frequency, drawn through
  those points; the area to the 0 dB line is the same curve closed along `y = 0.5`.
- **Handles.** One node per band at (`frequency`, `gain`); a band without a gain keeps
  `y = 0.5`. Drag sets both, limited to the plot; pinch or wheel sets `width` (one wheel
  notch = a twelfth of its travel) or flips `slope`.
- **Live** *(added 2026-11-24, T179; FR-073).* Behind the curve the plot shows the spectrum
  of the playing sound, the bands the engine reads of what enters the equaliser (ABI
  contract, revision 10) lifted by this curve at each band; its scale, tilt, fall and cost
  are the display's and stand in [effects-ui.md](effects-ui.md), "The equaliser's spectrum".

### Compressor

- **Gain computer** (levels in dB; `T` threshold, `R` ratio, `W` knee, `M` make-up):
  `out(x) = x` for `x ≤ T − W/2`; `x + (1/R − 1)·(x − T + W/2)² / (2W)` inside the knee;
  `T + (x − T)/R` above; plus `M`.
- **Detector.** `x = 20·log10(max(|L|, |R|, 10⁻⁶))` per frame; `r = out(x) − x` is the
  reduction that frame asks for (≤ 0). Its peaks are followed first: `h = r` when `r < h`,
  otherwise `h += (1 − α_follower)·(r − h)`; then what is held is smoothed with the attack:
  `g += (1 − α_attack)·(h − g)` (`α = exp(−1 / (τ·rate))`; the decoupled smooth peak
  detector of Giannoulis, Massberg and Reiss, "Digital Dynamic Range Compressor Design",
  JAES 2012). Both sides are multiplied by the same gain, `10^((g + M) / 20)`. A steady tone
  therefore rests on the curve at its PEAK level whatever its waveform: a 1 kHz sine within
  0.03 dB at a release of 60 ms or more and 0.12 dB at the 10 ms release, more only where the
  follower is short beside the tone's period (0.41 dB at 41 Hz over the fixtures, at
  "Punchy"), never by more than the part `1 − e^(−half a cycle / τ_follower)` of the
  reduction. *(Amended 2026-11-24, T173, by the owner's decision of that day: until then the
  reduction of every frame was smoothed, with the attack coefficient when it deepened and
  the release coefficient when it recovered, and a steady sine rested 0.1 to 2.7 dB shallower
  than the drawn curve, 1.0 dB at the defaults; SC-003's 0.5 dB held for a square wave only.)*
- **Attack and Release.** Attack is the time the gain takes to cover 63 % of the way to a
  deeper reduction (`τ_attack`). Release is the time the gain takes to come back by 63 %
  after the sound falls. That way back is the follower's letting go seen through the attack's
  smoothing, two one-poles in series, so the follower's time constant is Release less the
  Attack and never under half of Release: `τ_follower = max(Release / 2, Release − Attack)`.
  Where Attack ≤ Release / 2 the gain is back by 63 % within 7.3 % of Release (the most at
  exactly half; 6.7 % at the worst of the tested grid; under 1 % for every preset but
  "Punchy", 6.4 %). Where Attack > Release / 2 the follower stays at Release / 2, because a
  shorter one would let go of a tone's peaks between them, and the smoothing cannot bring the
  gain back faster than it moves it: the way back is then the two one-poles' time of
  Release / 2 and Attack, the `t` with
  `(τ_f·e^(−t/τ_f) − τ_a·e^(−t/τ_a)) / (τ_f − τ_a) = 1/e`: 1.07 × Release at Attack =
  Release / 2, 1.59 × Release at Attack = Release, never less than Attack, and the Attack
  time itself where Attack is several times Release (205 ms at 200 ms and 10 ms).
  `ringSeconds()` is `4·(τ_follower + τ_attack)`: four Release times where Attack ≤
  Release / 2. *(Amended 2026-11-24, T173: on that day's first form the follower's time
  constant was Release itself and the gain came back after about Release + Attack, 115 ms
  for "Punchy"'s 80.)*
- **Primed start.** For the first 10 ms after `reset()` the smoothing is left out, `g = h`:
  a compressor that starts in the middle of a sound (switched on, added, moved, the transport
  started inside a clip) is at the reduction that sound asks for by its first peak, and its
  make-up gain is never heard alone for the length of its attack (FR-051). 10 ms is the
  rack's own fade of a starting effect, and holds the peak of every pitch above 50 Hz (all
  but 0.4 dB of a 41 Hz tone's). A −6 dB tone met at Make-up +24 dB never leaves more than
  0.6 dB above its settled level (9 dB before). A sound that itself begins inside those
  10 ms, a note that wakes an idle compressor, is met by its reduction at once as well: the
  first 10 ms of that one note do not get the attack's overshoot. *(Added 2026-11-24, T173.)*
- **Curve.** `x = (in + 60)/60`, `y = (out + 60)/60` cut at the top edge: a line, the knee as
  one `Q` segment with its control point at (`T`, `T + M`), a line; exact. Behind it the
  dashed diagonal.
- **Handles.** `threshold` on the curve at `in = T`, dragged sideways; `ratio` at the curve's
  right end (`in = 0 dB`), dragged up and down, present while `T ≤ −3 dB`.
- **Live.** The engine publishes, for a watched compressor, the block's deepest reduction and
  its input peak (ABI contract); the meter draws the reduction, the marker sits on the curve
  at the input peak. Since 2026-11-24 (T180, FR-074) the input peak is also drawn along the
  input axis under the plot, on the axis' own scale `x = (in + 60)/60`: a bar from the left
  edge to the level, and a mark that holds the highest level of the last two seconds and then
  falls 20 dB a second.

### Reverb

- **Network.** Mono sum → pre-delay line (smoothed, 0…200 ms) → four series all-pass
  diffusers → a feedback delay network of eight lines (mutually prime lengths between 29 and
  56 ms, Householder feedback) with one absorption filter per line (below). Left and right
  are taken from alternate lines; the diffusers' direct path is part of the wet output, so
  the ring begins at the pre-delay. `out = (1 − mix)·dry + mix·wet`.
- **Absorption.** One pass of a line of `d` frames costs `low = −60·d/(rate·decay)` dB at
  low and middle pitches and `high = −60·d/(rate·decayHigh)` dB at 6 kHz, with the highs'
  decay `decayHigh = decay·(1 − 0.85·damping)` (never under 0.1 s). The filter is the gain
  `10^(low/20)` times a second-order high shelf, state in `double`: the cookbook's, with its
  midpoint at 3 kHz, the shelf slope `S = 1/(1 − m)` and the gain `20·log10(x)` dB, where
  `m = (tan(π·1 kHz/rate) / tan(π·3 kHz/rate))²`, `v = (tan(π·6 kHz/rate) / tan(π·3 kHz/rate))²`,
  `P = 10^((high − low)/10)` and `x` is the positive root of
  `v(v − m)·x² + (1 − m·v)(1 − P)·x − P·v(v − m) = 0`. That slope puts the shelf's level at
  1 kHz on 0 dB for every gain, and that gain puts its level at 6 kHz on `high − low`: a
  pass costs exactly `low` at 0 Hz and at 1 kHz and exactly `high` at 6 kHz at every Decay,
  every Damping and every rate, so Damping shortens the high pitches only. Around and above
  6 kHz the shelf is all but through: a sixth of an octave under 6 kHz a pass costs at most
  5.4 % less than `high`, anywhere above at most 13 % more. Between 0 Hz and 1 kHz the shelf
  has a shoulder (about 700 Hz) where a pass costs a little less than `low`: at most 9.7 %
  less at 48 kHz (10.7 % at 96 kHz), at Decay 0.65 s and Damping 1 on the longest line, where
  the cut at 6 kHz is its deepest (28 dB a pass); the filter stays under unity at every
  pitch. Decay and Damping are smoothed, the five coefficients recomputed once per control
  period while either moves and interpolated linearly in between. Measured (impulse,
  Schroeder's curve, a line fitted from −5 to −35 dB) over Decay 0.5, 1.8 and 10 s at
  Damping 0, 0.4 and 1 and the four presets: the 1 kHz octave band within 3.5 % of Decay,
  the 6 kHz third-octave band within 3.7 % of `decayHigh`, but 16 % long where `decayHigh`
  is at its floor of 0.1 s (Decay 0.5 s, Damping 1: two passes of the lines, of which the
  fit sees the diffusers' burst and the first). *(Amended 2026-11-24, T174, by the owner's
  decision of that day: until then the filter was a one-pole low-pass with the same two
  levels at 0 Hz and at 6 kHz, which took 1 kHz with it: the 1 kHz octave band fell 28 %
  sooner than Decay at Damping 1 and 6.8 % sooner for "Small Room", against SC-003's 15 %.)*
- **Curve.** `x = sqrt(t / 12 s)`; `y` is linear level. The plain sound: a bar at `x = 0` of
  height `1 − mix`. The ring: `mix·10^(−3·(t − pre)/decay)` from `t = pre` to `pre + decay`,
  24 points, through points, falling; the highs the same with `decayHigh`, fainter. The
  marker: a dashed vertical line at `pre`, labelled.
- **Handles.** The ring's end on the baseline (`decay`, sideways); the marker (`pre-delay`,
  sideways); the ring's start (`mix`, up and down). The marker's handle stands at the top of
  the marker's line up to 50 % Mix and at its foot above that, the end farther from the
  ring's start, which rides the same line: at the top alone the two would share a place at
  100 % Mix and the marker's could not be taken hold of (amended 2026-11-23 in Phase 11).

### Delay

- **Lines.** Two delay lines of 6.2 s, read with linear interpolation at a delay time that
  is smoothed (one-pole, 60 ms), so a change of time or tempo slides the echoes instead of
  clicking (FR-036); in each feedback path a one-pole low-pass (`damping`) and the feedback
  gain; with ping-pong the input is summed to the left line and the lines feed each other.
  `out = (1 − mix)·dry + mix·wet`.
- **Curve.** In time with the project `x = sqrt(beats / 8)` with a line on each beat and
  labels in beats; free `x = sqrt(t / 12 s)` with labels in seconds. The plain sound: a bar
  at `x = 0` of height `1 − mix`. Echo `n` (1…6): a bar at `n·time` of height
  `mix·feedback^(n − 1)`, dropped below 0.001; one falling curve through the tops; with
  ping-pong, odd echoes above and even echoes below a middle line marked L and R.
- **Handles.** The first echo's top (`time` sideways, stepping through the ten note values
  when in time; `mix` up and down); the second echo's top (`feedback` up and down).

## Presets (FR-061; the first of every list is the default above)

| Effect | Preset | Values |
|---|---|---|
| Distortion | Warm Tube | Tube, drive 25 %, tone 5 kHz, mix 80 %, output 0 dB |
| | Tape Glue | Tape, 20 %, 12 kHz, 100 %, 0 dB |
| | Crunch | Tube, 60 %, 6.5 kHz, 100 %, −2 dB |
| | Hard Clip | Clip, 75 %, 9 kHz, 100 %, −3 dB |
| Parametric EQ | Vocal Presence | Low cut 90 Hz 12 dB/oct; Bell 300 Hz −2.5 dB Q 1.2; Bell 3.5 kHz +3.5 dB Q 1; High shelf 10 kHz +2 dB |
| | Guitar Cut | Low cut 80 Hz 24 dB/oct; Bell 450 Hz −3 dB Q 1.4; Bell 3.2 kHz +4 dB Q 1; High shelf 10 kHz +1.5 dB (the design's values) |
| | Bass Boost | Low shelf 90 Hz +6 dB; Bell 250 Hz −2 dB Q 1; Bell 2.5 kHz 0 dB; High shelf 8 kHz 0 dB |
| | Low Cut | Low cut 80 Hz 24 dB/oct; the other three at their defaults |
| | Air | Low shelf 100 Hz 0 dB; Bell 400 Hz 0 dB; Bell 5 kHz +1.5 dB Q 0.7; High shelf 12 kHz +5 dB |
| Compressor | Gentle Glue | threshold −20 dB, ratio 2:1, attack 30 ms, release 250 ms, knee 12 dB, make-up 2 dB |
| | Vocal Leveller | −24 dB, 3:1, 5 ms, 120 ms, 8 dB, 5 dB |
| | Punchy | −18 dB, 5:1, 30 ms, 80 ms, 3 dB, 4 dB |
| | Limit Peaks | −6 dB, 20:1, 0.5 ms, 60 ms, 0 dB, 0 dB |
| Reverb | Small Room | decay 0.5 s, pre-delay 5 ms, damping 55 %, mix 18 % |
| | Plate | 2.4 s, 35 ms, 45 %, 38 % (the design's values) |
| | Large Hall | 4.5 s, 40 ms, 35 %, 30 % |
| | Dreamy Space | 8 s, 80 ms, 15 %, 50 % |
| Delay | Slapback | free 110 ms, feedback 0 %, damping 20 %, ping-pong off, mix 35 % |
| | Quarter Echo | Sync 1/4, 55 %, 40 %, off, 25 % |
| | Dotted Eighth | Sync dotted 1/8, 40 %, 30 %, off, 30 % |
| | Ping-Pong | Sync 1/8, 45 %, 25 %, on, 35 % |

The owner tunes these by ear in the design iteration; a changed value changes this table, the
oracle's table and nothing else.

## The oracle and the fixtures

`tools/effects_oracle.py` (Python standard library only) holds the formulas above once more,
written for reading rather than speed, and the preset table. `tools/make-effect-fixtures.py`
evaluates it for a fixed list of cases (every default, every preset, the extremes of every
setting) and writes two checked-in files: `engine/tests/fixtures/effect_fixtures.h` and
`shared/core/src/commonTest/kotlin/audio/tembra/core/effects/EffectFixtures.kt`. Its own test
(`python3 -m unittest discover -s tools/tests`) fails when either file is stale.

| What is compared | Kotlin (`commonTest`, JVM and simulator) | Engine (Catch2, rendered without a device) |
|---|---|---|
| EQ level at 31 third-octave frequencies | plot within 0.05 dB of the oracle | swept-sine response within 0.5 dB |
| Compressor level out for −60…0 dB in 6 dB steps | within 0.01 dB | a steady 1 kHz sine's peak after 2 s within 0.5 dB (a square wave as the second check); the attack reaches 63 % within 15 % of its time, and the gain is back by 63 % within 15 % of Release for every preset and for Attack 0.1, 1, 10, 30 and 100 ms against Release 10, 50, 85, 250 and 1000 ms wherever Attack ≤ Release / 2 (elsewhere within 2 % of the two one-poles' time of Release / 2 and Attack); a compressor that starts from `reset()` in the middle of a −6 dB tone at Make-up +24 dB passes no sample above the settled level plus 1 dB (amended 2026-11-24, T173) |
| Distortion output for a ramp of 41 inputs | within 10⁻⁴ | slow ramp, Tone 20 kHz, within 2 % of full scale |
| Reverb | ring's start and end times exact | 60 dB fall within 15 % of decay (octave band at 1 kHz) at Damping 0, 0.4 and 1 for Decay 0.5, 1.8 and 10 s and for the four presets, and of `decayHigh` in the 6 kHz third-octave band (20 % where it is at its floor of 0.1 s); a pass of every line exact at 0 Hz, 1 kHz and 6 kHz over the whole of both ranges at three rates; first wet frame within 2 ms of pre-delay (amended 2026-11-24, T174) |
| Delay | echo times and heights exact | echo times within 1 ms; echo-to-echo drop within 0.5 dB at damping 0 |
| Presets | every preset equals the oracle's table | the same table drives one render per preset: no value that is not a number, no sample above 4.0 |

## Catch2 tests (first)

`biquad_test` (cookbook coefficients against the oracle, stability under coefficient sweeps),
`eq_effect_test`, `compressor_effect_test`, `distortion_effect_test` (the fixed point at
−12 dB, the level bound of FR-023, `drive = 0` equals the input delayed by `L`),
`reverb_effect_test`, `delay_effect_test` (time glide without a step above the signal's own
slope), `effect_presence_test` (on, off, add, remove, move: no step; skipped at zero),
`effect_idle_test` (exact zeros after the ring plus one second; no cost while idle),
`effect_fuzz_test` (ten thousand random setting changes: finite, bounded), `effect_timing_test`
(one block through a rack of the five within the budget of the perf contract).
