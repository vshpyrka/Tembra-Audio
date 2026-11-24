"""The five effects' mathematics, stated once more for reading (feature 013, research R19).

The engine makes the sound in C++ and the plots draw it in Kotlin. This file is the third statement of the same
formulas, the one the other two are tested against: every formula, range, default and preset below is copied from
``specs/013-track-effects/contracts/effect-dsp.md`` and names its paragraph there. It is written to be read beside the
contract, not to be fast. ``make-effect-fixtures.py`` evaluates it for a fixed list of cases and writes the tables the
Catch2 and Kotlin tests compare with; ``tests/test_effects_oracle.py`` holds it to the contract's own claims.

A value that changes here changes the contract's table first, and the fixtures after it
(``python3 tools/make-effect-fixtures.py`` from ``app/``).

Standard library only. Settings travel as lists of numbers in the ABI's parameter order (the contract's "Settings"
tables): the same order the engine's atomic block, Kotlin's ``values()`` and the fixtures use.
"""
from __future__ import annotations

import math
from fractions import Fraction
from typing import NamedTuple

RATE = 48000.0  # Hz: the rate the fixtures are computed at (the engine prefers it; a device's own rate wins there)

# ----------------------------------------------------------------------------------------------------------------------
# Settings: range, default, parameter index ("Settings: stored value, range, default, parameter index")
# ----------------------------------------------------------------------------------------------------------------------

DISTORTION, EQ, COMPRESSOR, REVERB, DELAY = 1, 2, 3, 4, 5  # the ABI's kinds
EFFECT_NAMES = {DISTORTION: "Distortion", EQ: "Parametric EQ", COMPRESSOR: "Compressor", REVERB: "Reverb", DELAY: "Delay"}

TUBE, TAPE, CLIP = 0, 1, 2  # distortion: character
CHARACTER_NAMES = ("Tube", "Tape", "Clip")

LOW_CUT, LOW_SHELF, BELL, NOTCH, HIGH_SHELF, HIGH_CUT = 0, 1, 2, 3, 4, 5  # equaliser: band type
BAND_TYPE_NAMES = ("Low cut", "Low shelf", "Bell", "Notch", "High shelf", "High cut")
SLOPE_12, SLOPE_24 = 0, 1  # equaliser: a cut's slope, 12 or 24 dB per octave
EQ_BANDS = 4
EQ_BAND_SETTINGS = 6  # band b's setting n has the index 6·b + n

# The delay's ten note values, in the contract's order, with their lengths in quarter notes. The plain labels are the
# document's ("note": "1/4" in the session contract). No document spells the dotted and the triplet forms: they are
# written here with a dot and with a T.
NOTE_VALUES = (
    ("1/2", 2.0),
    ("1/4", 1.0),
    ("1/8", 0.5),
    ("1/16", 0.25),
    ("1/4.", 1.5),
    ("1/8.", 0.75),
    ("1/16.", 0.375),
    ("1/4T", 2.0 / 3.0),
    ("1/8T", 1.0 / 3.0),
    ("1/16T", 1.0 / 6.0),
)
QUARTER_NOTES = dict(NOTE_VALUES)


class Range(NamedTuple):
    """One row of a "Settings" table: the stored value's range. The defaults are the arguments of the five builders
    below."""

    name: str
    low: float
    high: float


# One tuple per kind, in parameter order. The equaliser's six rows repeat for each of its four bands.
RANGES = {
    DISTORTION: (
        Range("character", TUBE, CLIP),
        Range("drive", 0.0, 1.0),
        Range("tone", 500.0, 20000.0),  # Hz; nothing is removed at 20 kHz
        Range("mix", 0.0, 1.0),
        Range("output", -24.0, 12.0),  # dB
    ),
    EQ: (
        Range("on", 0.0, 1.0),
        Range("type", LOW_CUT, HIGH_CUT),
        Range("frequency", 20.0, 20000.0),  # Hz
        Range("gain", -18.0, 18.0),  # dB; Low shelf, Bell and High shelf only
        Range("width", 0.3, 12.0),  # Q, a higher figure is narrower; Bell and Notch only
        Range("slope", SLOPE_12, SLOPE_24),  # Low cut and High cut only
    ),
    COMPRESSOR: (
        Range("threshold", -60.0, 0.0),  # dB
        Range("ratio", 1.0, 20.0),
        Range("attack", 0.1, 200.0),  # ms
        Range("release", 10.0, 2000.0),  # ms
        Range("knee", 0.0, 24.0),  # dB
        Range("make-up", 0.0, 24.0),  # dB
    ),
    REVERB: (
        Range("decay", 0.2, 10.0),  # s
        Range("pre-delay", 0.0, 200.0),  # ms
        Range("damping", 0.0, 1.0),
        Range("mix", 0.0, 1.0),
    ),
    DELAY: (
        Range("sync", 0.0, 1.0),
        Range("time", 1.0, 2000.0),  # ms; the time while Sync is off
        Range("note", 1.0 / 6.0, 2.0),  # quarter notes here, one of NOTE_VALUES; the engine takes beats (note_beats)
        Range("feedback", 0.0, 0.95),
        Range("damping", 0.0, 1.0),
        Range("ping-pong", 0.0, 1.0),
        Range("mix", 0.0, 1.0),
    ),
}


def distortion(character=TUBE, drive=0.35, tone=8000.0, mix=1.0, output=0.0) -> list[float]:
    """A distortion's five settings in parameter order; every argument left out is the default."""
    return [float(character), drive, tone, mix, output]


def band(band_type, frequency, gain=0.0, width=1.0, slope=SLOPE_12, on=True) -> list[float]:
    """One equaliser band's six settings in parameter order."""
    return [1.0 if on else 0.0, float(band_type), frequency, gain, width, float(slope)]


# A new equaliser is flat (FR-024): a Low shelf, two Bells and a High shelf, every gain at 0 dB, every band on.
DEFAULT_BANDS = (band(LOW_SHELF, 100.0), band(BELL, 400.0), band(BELL, 2500.0), band(HIGH_SHELF, 8000.0))


def eq(band1=DEFAULT_BANDS[0], band2=DEFAULT_BANDS[1], band3=DEFAULT_BANDS[2], band4=DEFAULT_BANDS[3]) -> list[float]:
    """An equaliser's twenty-four settings: four bands of six, band b's setting n at 6·b + n."""
    return [*band1, *band2, *band3, *band4]


def compressor(threshold=-18.0, ratio=4.0, attack=10.0, release=150.0, knee=6.0, makeup=0.0) -> list[float]:
    """A compressor's six settings in parameter order."""
    return [threshold, ratio, attack, release, knee, makeup]


def reverb(decay=1.8, pre_delay=20.0, damping=0.4, mix=0.25) -> list[float]:
    """A reverb's four settings in parameter order: decay in seconds, pre-delay in milliseconds."""
    return [decay, pre_delay, damping, mix]


def delay(sync=True, time=350.0, note="1/4", feedback=0.35, damping=0.3, ping_pong=False, mix=0.3) -> list[float]:
    """A delay's seven settings in parameter order. Both times are stored: the free one in milliseconds and the note
    value, here as its length in quarter notes."""
    return [1.0 if sync else 0.0, time, QUARTER_NOTES[note], feedback, damping, 1.0 if ping_pong else 0.0, mix]


# ----------------------------------------------------------------------------------------------------------------------
# Presets ("Presets"; FR-061). The first of every list is the default. A setting a preset's row does not name keeps its
# default: an equaliser band's switch, a cut's unused gain, a free delay's note value, a synced delay's free time.
# ----------------------------------------------------------------------------------------------------------------------

PRESETS = {
    DISTORTION: (
        ("Default", distortion()),
        ("Warm Tube", distortion(TUBE, drive=0.25, tone=5000.0, mix=0.8, output=0.0)),
        ("Tape Glue", distortion(TAPE, drive=0.2, tone=12000.0, mix=1.0, output=0.0)),
        ("Crunch", distortion(TUBE, drive=0.6, tone=6500.0, mix=1.0, output=-2.0)),
        ("Hard Clip", distortion(CLIP, drive=0.75, tone=9000.0, mix=1.0, output=-3.0)),
    ),
    EQ: (
        ("Default", eq()),
        (
            "Vocal Presence",
            eq(
                band(LOW_CUT, 90.0, slope=SLOPE_12),
                band(BELL, 300.0, gain=-2.5, width=1.2),
                band(BELL, 3500.0, gain=3.5, width=1.0),
                band(HIGH_SHELF, 10000.0, gain=2.0),
            ),
        ),
        (
            "Guitar Cut",
            eq(
                band(LOW_CUT, 80.0, slope=SLOPE_24),
                band(BELL, 450.0, gain=-3.0, width=1.4),
                band(BELL, 3200.0, gain=4.0, width=1.0),
                band(HIGH_SHELF, 10000.0, gain=1.5),
            ),
        ),
        (
            "Bass Boost",
            eq(
                band(LOW_SHELF, 90.0, gain=6.0),
                band(BELL, 250.0, gain=-2.0, width=1.0),
                band(BELL, 2500.0, gain=0.0),
                band(HIGH_SHELF, 8000.0, gain=0.0),
            ),
        ),
        ("Low Cut", eq(band1=band(LOW_CUT, 80.0, slope=SLOPE_24))),
        (
            "Air",
            eq(
                band(LOW_SHELF, 100.0, gain=0.0),
                band(BELL, 400.0, gain=0.0),
                band(BELL, 5000.0, gain=1.5, width=0.7),
                band(HIGH_SHELF, 12000.0, gain=5.0),
            ),
        ),
    ),
    COMPRESSOR: (
        ("Default", compressor()),
        ("Gentle Glue", compressor(threshold=-20.0, ratio=2.0, attack=30.0, release=250.0, knee=12.0, makeup=2.0)),
        ("Vocal Leveller", compressor(threshold=-24.0, ratio=3.0, attack=5.0, release=120.0, knee=8.0, makeup=5.0)),
        ("Punchy", compressor(threshold=-18.0, ratio=5.0, attack=30.0, release=80.0, knee=3.0, makeup=4.0)),
        ("Limit Peaks", compressor(threshold=-6.0, ratio=20.0, attack=0.5, release=60.0, knee=0.0, makeup=0.0)),
    ),
    REVERB: (
        ("Default", reverb()),
        ("Small Room", reverb(decay=0.5, pre_delay=5.0, damping=0.55, mix=0.18)),
        ("Plate", reverb(decay=2.4, pre_delay=35.0, damping=0.45, mix=0.38)),
        ("Large Hall", reverb(decay=4.5, pre_delay=40.0, damping=0.35, mix=0.30)),
        ("Dreamy Space", reverb(decay=8.0, pre_delay=80.0, damping=0.15, mix=0.5)),
    ),
    DELAY: (
        ("Default", delay()),
        ("Slapback", delay(sync=False, time=110.0, feedback=0.0, damping=0.2, ping_pong=False, mix=0.35)),
        ("Quarter Echo", delay(sync=True, note="1/4", feedback=0.55, damping=0.4, ping_pong=False, mix=0.25)),
        ("Dotted Eighth", delay(sync=True, note="1/8.", feedback=0.4, damping=0.3, ping_pong=False, mix=0.3)),
        ("Ping-Pong", delay(sync=True, note="1/8", feedback=0.45, damping=0.25, ping_pong=True, mix=0.35)),
    ),
}


def default_of(kind: int) -> list[float]:
    """The settings of a new effect of [kind]."""
    return list(PRESETS[kind][0][1])


# ----------------------------------------------------------------------------------------------------------------------
# Levels and the plots' axes ("Sound (engine) and curve (plot)": the unit square, x from the left edge 0 to the right
# edge 1, y from the bottom 0 to the top 1)
# ----------------------------------------------------------------------------------------------------------------------

# The 31 nominal third-octave frequencies from 20 Hz to 20 kHz: where the equaliser's level is compared.
THIRD_OCTAVE_HZ = (
    20.0, 25.0, 31.5, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0,
    200.0, 250.0, 315.0, 400.0, 500.0, 630.0, 800.0, 1000.0, 1250.0, 1600.0,
    2000.0, 2500.0, 3150.0, 4000.0, 5000.0, 6300.0, 8000.0, 10000.0, 12500.0, 16000.0,
    20000.0,
)

EQ_LOW_DB, EQ_HIGH_DB = -18.0, 18.0  # the equaliser plot, bottom and top
COMPRESSOR_LOW_DB, COMPRESSOR_HIGH_DB = -60.0, 0.0  # the compressor plot, both axes
TIME_SPAN_SECONDS = 12.0  # the reverb's plot and the free delay's
BEATS_SPAN = 8.0  # the delay's plot in time with the project


def frequency_x(hz: float) -> float:
    """The equaliser's pitch axis: x = log10(f / 20) / 3, so 20 Hz is 0 and 20 kHz is 1."""
    return math.log10(hz / 20.0) / 3.0


def frequency_at(x: float) -> float:
    """The inverse of [frequency_x]."""
    return 20.0 * 10.0 ** (3.0 * x)


def decibel_y(db: float, low: float, high: float) -> float:
    """A level axis from [low] at 0 to [high] at 1: the equaliser's y = (dB + 18) / 36, the compressor's
    x = (in + 60) / 60 and y = (out + 60) / 60."""
    return (db - low) / (high - low)


def decibel_at(y: float, low: float, high: float) -> float:
    """The inverse of [decibel_y]."""
    return low + y * (high - low)


def time_x(seconds: float, span: float = TIME_SPAN_SECONDS) -> float:
    """The square-root time axis of the reverb and of the free delay: x = sqrt(t / 12 s). It keeps a 20 ms pre-delay
    apart from the left edge and a 10 s ring inside the plot."""
    return math.sqrt(seconds / span)


def time_at(x: float, span: float = TIME_SPAN_SECONDS) -> float:
    """The inverse of [time_x]."""
    return span * x * x


def beats_x(beats: float, span: float = BEATS_SPAN) -> float:
    """The delay's axis in time with the project: x = sqrt(beats / 8)."""
    return math.sqrt(beats / span)


def beats_at(x: float, span: float = BEATS_SPAN) -> float:
    """The inverse of [beats_x]."""
    return span * x * x


def sample_xy(sample: float) -> float:
    """The distortion plot's two axes: x = (in + 1) / 2, y = (out + 1) / 2."""
    return (sample + 1.0) / 2.0


# ----------------------------------------------------------------------------------------------------------------------
# Distortion ("Distortion": Shaper, Level, Curve)
# ----------------------------------------------------------------------------------------------------------------------

FIXED_POINT = 0.25  # the "−12 dB" sample the level factor pins (−12.04 dBFS)


def softening(drive: float) -> float:
    """s: how far the character has come in; it grows over the first quarter of Drive and stays at 1."""
    return min(1.0, drive / 0.25)


def drive_gain(drive: float) -> float:
    """g: Drive is 30 dB of gain into the shaper, 10^(30·drive/20)."""
    return 10.0 ** (30.0 * drive / 20.0)


def unit_saturator(u: float, w: float) -> float:
    """Qs(u, w) for u ≥ 0: a line up to 1 − w, a parabola across the knee to 1 + w, a flat top at 1. Softness w = 0 is
    the hard corner min(u, 1)."""
    if w == 0.0:
        return min(u, 1.0)
    if u <= 1.0 - w:
        return u
    if u < 1.0 + w:
        return u - (u - 1.0 + w) ** 2 / (4.0 * w)
    return 1.0


class Shape(NamedTuple):
    """A character's ceiling c and softness w per side at one Drive."""

    ceiling_up: float  # c⁺
    ceiling_down: float  # c⁻
    softness_up: float  # w⁺
    softness_down: float  # w⁻


def shape_of(character: int, drive: float) -> Shape:
    """The contract's table: Tube is rounded and lopsided, Tape rounded and even, Clip straight with sharp corners."""
    s = softening(drive)
    if character == TUBE:
        return Shape(ceiling_up=1.0 - 0.3 * s, ceiling_down=1.0, softness_up=s, softness_down=0.5 * s)
    if character == TAPE:
        return Shape(ceiling_up=1.0, ceiling_down=1.0, softness_up=s, softness_down=s)
    if character == CLIP:
        return Shape(ceiling_up=1.0, ceiling_down=1.0, softness_up=0.0, softness_down=0.0)
    raise ValueError(f"no character {character}")


def saturate(u: float, character: int, drive: float) -> float:
    """S(u): c⁺·Qs(u/c⁺, w⁺) for u ≥ 0 and −c⁻·Qs(−u/c⁻, w⁻) below."""
    shape = shape_of(character, drive)
    if u >= 0.0:
        return shape.ceiling_up * unit_saturator(u / shape.ceiling_up, shape.softness_up)
    return -shape.ceiling_down * unit_saturator(-u / shape.ceiling_down, shape.softness_down)


def level_factor(character: int, drive: float) -> float:
    """k = 0.25·(1 − 0.05·s) / ((S(0.25·g) − S(−0.25·g)) / 2): a −12 dB tone keeps its peak-to-peak (less 5 % once the
    character is fully in), so Drive changes the character and Output the level (the contract's amended formula)."""
    s = softening(drive)
    g = drive_gain(drive)
    half_swing = (saturate(FIXED_POINT * g, character, drive) - saturate(-FIXED_POINT * g, character, drive)) / 2.0
    return FIXED_POINT * (1.0 - 0.05 * s) / half_swing


def shaped(x: float, character: int, drive: float) -> float:
    """The shaped sample k·S(g·x). At Drive 0 the shaper is skipped: the sound is the input."""
    if drive == 0.0:
        return x
    return level_factor(character, drive) * saturate(drive_gain(drive) * x, character, drive)


def distortion_curve(x: float, character: int, drive: float, mix: float) -> float:
    """What the plot draws for an input from −1 to 1: out = (1 − mix)·in + mix·k·S(g·in). Tone and Output are not part
    of the curve."""
    return (1.0 - mix) * x + mix * shaped(x, character, drive)


def tone_level_change_db(character: int, drive: float, amplitude: float = FIXED_POINT, steps: int = 4096) -> float:
    """How much the level of a steady tone moves through the shaper at Mix 100 %, Tone 20 kHz and Output 0 dB (FR-023).

    "Level" is read as the contract's Level paragraph implies: the RMS of the sound that leaves, after the Tube's DC
    blocker has taken its mean away, against the RMS of the tone that went in. The tone keeps its peak-to-peak, so the
    level falls by 0.45 dB (the 5 %) while it is still a sine and rises towards a square wave's +3 dB as Drive flattens
    its tops: −0.45 to +2.3 dB over the whole range, the figures the contract gives."""
    out = [shaped(amplitude * math.sin(2.0 * math.pi * (i + 0.5) / steps), character, drive) for i in range(steps)]
    mean = sum(out) / steps
    rms = math.sqrt(sum((sample - mean) ** 2 for sample in out) / steps)
    return 20.0 * math.log10(rms / (amplitude / math.sqrt(2.0)))


# ----------------------------------------------------------------------------------------------------------------------
# Parametric EQ ("Parametric EQ": Filters, Curve). Audio EQ Cookbook, R. Bristow-Johnson.
# ----------------------------------------------------------------------------------------------------------------------

# The cuts are Butterworth: one section for 12 dB per octave, two for 24. The contract gives the Q of each section to
# four decimals and these are the figures used, so that the three implementations agree to the last digit.
BUTTERWORTH_Q = {SLOPE_12: (0.7071,), SLOPE_24: (0.5412, 1.3066)}
SHELF_SLOPE = 1.0  # the cookbook's S: the steepest shelf that does not overshoot
LEVEL_FLOOR_DB = -120.0  # a level is never reported below it (a notch's centre is silence)


class Biquad(NamedTuple):
    """One second-order section, y[n] = b0·x[n] + b1·x[n−1] + b2·x[n−2] − a1·y[n−1] − a2·y[n−2]: the cookbook's six
    coefficients divided by its a0."""

    b0: float
    b1: float
    b2: float
    a1: float
    a2: float


def _normalised(b0: float, b1: float, b2: float, a0: float, a1: float, a2: float) -> Biquad:
    return Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)


def low_pass(hz: float, q: float, rate: float = RATE) -> Biquad:
    """The cookbook's LPF: a section of the High cut."""
    w0 = 2.0 * math.pi * hz / rate
    cos_w0 = math.cos(w0)
    alpha = math.sin(w0) / (2.0 * q)
    return _normalised((1.0 - cos_w0) / 2.0, 1.0 - cos_w0, (1.0 - cos_w0) / 2.0, 1.0 + alpha, -2.0 * cos_w0, 1.0 - alpha)


def high_pass(hz: float, q: float, rate: float = RATE) -> Biquad:
    """The cookbook's HPF: a section of the Low cut."""
    w0 = 2.0 * math.pi * hz / rate
    cos_w0 = math.cos(w0)
    alpha = math.sin(w0) / (2.0 * q)
    return _normalised((1.0 + cos_w0) / 2.0, -(1.0 + cos_w0), (1.0 + cos_w0) / 2.0, 1.0 + alpha, -2.0 * cos_w0, 1.0 - alpha)


def notch(hz: float, q: float, rate: float = RATE) -> Biquad:
    """The cookbook's notch."""
    w0 = 2.0 * math.pi * hz / rate
    cos_w0 = math.cos(w0)
    alpha = math.sin(w0) / (2.0 * q)
    return _normalised(1.0, -2.0 * cos_w0, 1.0, 1.0 + alpha, -2.0 * cos_w0, 1.0 - alpha)


def peaking(hz: float, gain_db: float, q: float, rate: float = RATE) -> Biquad:
    """The cookbook's peaking EQ: the Bell."""
    a = 10.0 ** (gain_db / 40.0)
    w0 = 2.0 * math.pi * hz / rate
    cos_w0 = math.cos(w0)
    alpha = math.sin(w0) / (2.0 * q)
    return _normalised(1.0 + alpha * a, -2.0 * cos_w0, 1.0 - alpha * a, 1.0 + alpha / a, -2.0 * cos_w0, 1.0 - alpha / a)


def _shelf_alpha(a: float, w0: float, slope: float = SHELF_SLOPE) -> float:
    return math.sin(w0) / 2.0 * math.sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)


def low_shelf(hz: float, gain_db: float, rate: float = RATE) -> Biquad:
    """The cookbook's low shelf at shelf slope 1."""
    a = 10.0 ** (gain_db / 40.0)
    w0 = 2.0 * math.pi * hz / rate
    cos_w0 = math.cos(w0)
    beta = 2.0 * math.sqrt(a) * _shelf_alpha(a, w0)
    return _normalised(
        a * ((a + 1.0) - (a - 1.0) * cos_w0 + beta),
        2.0 * a * ((a - 1.0) - (a + 1.0) * cos_w0),
        a * ((a + 1.0) - (a - 1.0) * cos_w0 - beta),
        (a + 1.0) + (a - 1.0) * cos_w0 + beta,
        -2.0 * ((a - 1.0) + (a + 1.0) * cos_w0),
        (a + 1.0) + (a - 1.0) * cos_w0 - beta,
    )


def high_shelf(hz: float, gain_db: float, rate: float = RATE, slope: float = SHELF_SLOPE) -> Biquad:
    """The cookbook's high shelf at shelf slope [slope]: 1 for the equaliser's band; the reverb's absorption asks for
    a little more ([absorption])."""
    a = 10.0 ** (gain_db / 40.0)
    w0 = 2.0 * math.pi * hz / rate
    cos_w0 = math.cos(w0)
    beta = 2.0 * math.sqrt(a) * _shelf_alpha(a, w0, slope)
    return _normalised(
        a * ((a + 1.0) + (a - 1.0) * cos_w0 + beta),
        -2.0 * a * ((a - 1.0) + (a + 1.0) * cos_w0),
        a * ((a + 1.0) + (a - 1.0) * cos_w0 - beta),
        (a + 1.0) - (a - 1.0) * cos_w0 + beta,
        2.0 * ((a - 1.0) - (a + 1.0) * cos_w0),
        (a + 1.0) - (a - 1.0) * cos_w0 - beta,
    )


def band_sections(band_type: int, hz: float, gain_db: float, q: float, slope: int, rate: float = RATE) -> list[Biquad]:
    """The one or two sections of a band. Each type reads only its own settings (FR-024): the gain is the shelves' and
    the Bell's, the width the Bell's and the Notch's, the slope the cuts'."""
    if band_type == LOW_CUT:
        return [high_pass(hz, section_q, rate) for section_q in BUTTERWORTH_Q[slope]]
    if band_type == HIGH_CUT:
        return [low_pass(hz, section_q, rate) for section_q in BUTTERWORTH_Q[slope]]
    if band_type == LOW_SHELF:
        return [low_shelf(hz, gain_db, rate)]
    if band_type == HIGH_SHELF:
        return [high_shelf(hz, gain_db, rate)]
    if band_type == BELL:
        return [peaking(hz, gain_db, q, rate)]
    if band_type == NOTCH:
        return [notch(hz, q, rate)]
    raise ValueError(f"no band type {band_type}")


def magnitude_squared(section: Biquad, hz: float, rate: float = RATE) -> float:
    """|H|² of one section at [hz], the contract's formula as it is written:
    (b0² + b1² + b2² + 2(b0b1 + b1b2)·cos ω + 2·b0b2·cos 2ω) / (1 + a1² + a2² + 2(a1 + a1a2)·cos ω + 2·a2·cos 2ω).

    Its terms cancel where the filter's poles and zeros sit close to ω = 0: a narrow band at the bottom of the range.
    In double precision the loss is under 0.001 dB for every case the fixtures hold, but it grows to 0.14 dB for a Bell
    of Q 12 and +18 dB at 20 Hz (measured against 50-digit arithmetic), and single precision cannot carry the formula
    at all. [response_power] is the same quantity without the loss, and the one the levels here are taken from."""
    b0, b1, b2, a1, a2 = section
    w = 2.0 * math.pi * hz / rate
    cos_w, cos_2w = math.cos(w), math.cos(2.0 * w)
    numerator = b0 * b0 + b1 * b1 + b2 * b2 + 2.0 * (b0 * b1 + b1 * b2) * cos_w + 2.0 * b0 * b2 * cos_2w
    denominator = 1.0 + a1 * a1 + a2 * a2 + 2.0 * (a1 + a1 * a2) * cos_w + 2.0 * a2 * cos_2w
    return numerator / denominator


def response_power(section: Biquad, hz: float, rate: float = RATE) -> float:
    """|H|² of one section at [hz] to the last digit: the formula above with cos ω = 1 − 2φ and cos 2ω = 1 − 8φ + 8φ²,
    where φ = sin²(ω/2), added up in exact fractions.

    At 20 Hz cos ω is 0.9999966: a double keeps about ten digits of what distinguishes it from 1, and the sums of the
    formula above (b0 + b1 + b2 is a few millionths of its terms for a Bell at 20 Hz) lose most of those. φ keeps all
    sixteen digits of the frequency, and a fraction loses none in the sums."""
    b0, b1, b2, a1, a2 = (Fraction(coefficient) for coefficient in section)
    phi = Fraction(math.sin(math.pi * hz / rate) ** 2)
    numerator = (b0 + b1 + b2) ** 2 - 4 * (b0 * b1 + 4 * b0 * b2 + b1 * b2) * phi + 16 * b0 * b2 * phi**2
    denominator = (1 + a1 + a2) ** 2 - 4 * (a1 + 4 * a2 + a1 * a2) * phi + 16 * a2 * phi**2
    return float(numerator / denominator)


def level_db(sections: list[Biquad], hz: float, rate: float = RATE) -> float:
    """The level of [sections] in series at [hz]: the product of their magnitudes in dB, never below LEVEL_FLOOR_DB.
    Without a section the sound is unchanged: 0 dB."""
    power = 1.0
    for section in sections:
        power *= response_power(section, hz, rate)
    return 10.0 * math.log10(max(power, 10.0 ** (LEVEL_FLOOR_DB / 10.0)))


def level_db_as_written(sections: list[Biquad], hz: float, rate: float = RATE) -> float:
    """[level_db] through the contract's closed formula: what an implementation that follows it to the letter gives.
    The fixtures hold no case where the two differ by more than 0.001 dB."""
    power = 1.0
    for section in sections:
        power *= magnitude_squared(section, hz, rate)
    return 10.0 * math.log10(max(power, 10.0 ** (LEVEL_FLOOR_DB / 10.0)))


class Band(NamedTuple):
    """One band's six settings, read from the equaliser's twenty-four."""

    on: bool
    type: int
    hz: float
    gain_db: float
    q: float
    slope: int


def bands_of(values: list[float]) -> list[Band]:
    """The four bands of an equaliser's settings (band b's setting n at 6·b + n)."""
    bands = []
    for b in range(EQ_BANDS):
        on, band_type, hz, gain_db, q, slope = values[EQ_BAND_SETTINGS * b:EQ_BAND_SETTINGS * (b + 1)]
        bands.append(Band(on >= 0.5, int(round(band_type)), hz, gain_db, q, int(round(slope))))
    return bands


def sounds(candidate: Band) -> bool:
    """A band that is off, and a Bell or a shelf at 0 dB, are skipped: they change nothing."""
    if not candidate.on:
        return False
    return not (candidate.type in (LOW_SHELF, BELL, HIGH_SHELF) and candidate.gain_db == 0.0)


def eq_sections(values: list[float], rate: float = RATE) -> list[Biquad]:
    """Every section an equaliser with these settings runs, in band order."""
    sections = []
    for candidate in bands_of(values):
        if sounds(candidate):
            sections += band_sections(candidate.type, candidate.hz, candidate.gain_db, candidate.q, candidate.slope, rate)
    return sections


def eq_level_db(values: list[float], hz: float, rate: float = RATE) -> float:
    """The level change of the whole equaliser at [hz]: what its plot draws and what a swept sine measures."""
    return level_db(eq_sections(values, rate), hz, rate)


# ----------------------------------------------------------------------------------------------------------------------
# Compressor ("Compressor": Gain computer)
# ----------------------------------------------------------------------------------------------------------------------


def compressor_out_db(in_db: float, threshold: float, ratio: float, knee: float, makeup: float) -> float:
    """The level that leaves for a steady level [in_db] that enters, all in dB: the input up to the knee, a parabola
    across it, the ratio's line above it, the whole lifted by the make-up. A knee of 0 dB is a sharp corner."""
    if in_db <= threshold - knee / 2.0:
        out = in_db
    elif in_db < threshold + knee / 2.0:
        out = in_db + (1.0 / ratio - 1.0) * (in_db - threshold + knee / 2.0) ** 2 / (2.0 * knee)
    else:
        out = threshold + (in_db - threshold) / ratio
    return out + makeup


# ----------------------------------------------------------------------------------------------------------------------
# Reverb ("Reverb": Absorption for the highs' decay and the lines' filter, Curve)
# ----------------------------------------------------------------------------------------------------------------------

RING_POINTS = 24
ABSORPTION_HIGHS_HZ = 6000.0  # where a pass of a line costs the highs' level
ABSORPTION_MIDS_HZ = 1000.0  # where it costs the low pitches' level, as at 0 Hz
ABSORPTION_SHELF_HZ = 3000.0  # the midpoint of the absorption's shelf


def decay_high(decay: float, damping: float) -> float:
    """The highs' decay in seconds: decay·(1 − 0.85·damping), never under 0.1 s."""
    return max(0.1, decay * (1.0 - 0.85 * damping))


def pass_db(line_seconds: float, decay: float) -> float:
    """What one pass of a line of [line_seconds] costs a sound that is to fall by 60 dB in [decay]: −60·d/(rate·decay)
    dB for a line of d frames."""
    return -60.0 * line_seconds / decay


def absorption(line_seconds: float, decay: float, damping: float, rate: float = RATE) -> Biquad:
    """The absorption filter of a line of [line_seconds] (amended 2026-11-24, T174; a one-pole low-pass with the same
    levels at 0 Hz and 6 kHz stood here in the engine until then and shortened 1 kHz with the highs): the gain
    10^(low/20) times the cookbook's high shelf with its midpoint at 3 kHz, the slope S = 1/(1 − m) and the gain
    20·log10(x) dB, where low and high are [pass_db] for decay and for [decay_high], m and v are the squares of 1 kHz
    and of 6 kHz over the midpoint as the cookbook's prototype sees them (tan(π·f/rate)), P = 10^((high − low)/10)
    and x is the positive root of v(v − m)·x² + (1 − m·v)(1 − P)·x − P·v(v − m) = 0. A pass then costs exactly low at
    0 Hz and at 1 kHz and exactly high at 6 kHz."""
    low = pass_db(line_seconds, decay)
    high = pass_db(line_seconds, decay_high(decay, damping))
    shelf_tan = math.tan(math.pi * ABSORPTION_SHELF_HZ / rate)
    m = (math.tan(math.pi * ABSORPTION_MIDS_HZ / rate) / shelf_tan) ** 2
    v = (math.tan(math.pi * ABSORPTION_HIGHS_HZ / rate) / shelf_tan) ** 2
    power = 10.0 ** ((high - low) / 10.0)
    square = v * (v - m)
    linear = (1.0 - m * v) * (1.0 - power)
    x = 2.0 * square * power / (linear + math.sqrt(linear * linear + 4.0 * square * square * power))
    shelf = high_shelf(ABSORPTION_SHELF_HZ, 20.0 * math.log10(x), rate, slope=1.0 / (1.0 - m))
    gain = 10.0 ** (low / 20.0)
    return Biquad(gain * shelf.b0, gain * shelf.b1, gain * shelf.b2, shelf.a1, shelf.a2)


def ring_start(pre_delay_ms: float) -> float:
    """Where the ring begins, in seconds: at the pre-delay."""
    return pre_delay_ms / 1000.0


def ring_level(seconds_into_ring: float, decay: float, mix: float) -> float:
    """The ring's linear level a time after its start: mix·10^(−3·t/decay), which is 60 dB down when decay has
    passed."""
    return mix * 10.0 ** (-3.0 * seconds_into_ring / decay)


def ring_curve(pre_delay_ms: float, decay: float, mix: float) -> list[tuple[float, float]]:
    """The ring as the plot draws it: 24 points (time in seconds, level) from the pre-delay, at the height Mix sets, to
    the pre-delay plus [decay], where it has fallen by 60 dB. The contract gives the two ends and the count; the points
    are taken evenly in time between them. The highs' curve is the same call with [decay_high]."""
    start = ring_start(pre_delay_ms)
    points = []
    for i in range(RING_POINTS):
        into = decay * i / (RING_POINTS - 1)
        points.append((start + into, ring_level(into, decay, mix)))
    return points


# ----------------------------------------------------------------------------------------------------------------------
# Delay ("Settings" for the note values, "Delay": Curve)
# ----------------------------------------------------------------------------------------------------------------------

MAX_ECHOES = 6
ECHO_FLOOR = 0.001  # an echo lower than this is not drawn


def note_beats(quarter_notes: float, beat_unit: int) -> float:
    """A note value in the project's beats, the figure the engine takes: a quarter note is one beat where the signature
    counts quarters ([beat_unit] 4) and two where it counts eighths (8), as GridSize.beatsOf has it."""
    return quarter_notes * beat_unit / 4.0


def echo_time_ms(sync: float, free_ms: float, quarter_notes: float, tempo_bpm: float, beat_unit: int) -> float:
    """The time between echoes in milliseconds: the note value at the project's tempo while Sync is on (a beat lasts
    60 000 / BPM), the free time otherwise. The first three arguments are the delay's settings 0, 1 and 2."""
    if sync >= 0.5:
        return note_beats(quarter_notes, beat_unit) * 60000.0 / tempo_bpm
    return free_ms


def echoes(time_ms: float, feedback: float, mix: float) -> list[tuple[float, float]]:
    """The echoes the plot draws: echo n (1 to 6) at n·time with the height mix·feedback^(n − 1), until one falls below
    0.001."""
    drawn = []
    for n in range(1, MAX_ECHOES + 1):
        height = mix * feedback ** (n - 1)
        if height < ECHO_FLOOR:
            break
        drawn.append((n * time_ms, height))
    return drawn
