#!/usr/bin/env python3
"""Write the effects' fixtures from the oracle (feature 013, research R19; contracts/effect-dsp.md, "The oracle and
the fixtures").

Evaluates tools/effects_oracle.py for a fixed list of cases (every default, every preset, the extremes of every
setting) and writes the two generated, checked-in files that the engine's and the plots' tests compare with:

    engine/tests/fixtures/effect_fixtures.h                                           C++, namespace tembra::fixtures
    shared/core/src/commonTest/kotlin/audio/tembra/core/effects/EffectFixtures.kt     Kotlin, object EffectFixtures

Both hold the same tables under the same names; each file's header describes every table. Run it after a change to
the oracle, to a preset or to the list of cases below, and commit the two files with the change.

    python3 tools/make-effect-fixtures.py            # from app/: writes each file that is stale
    python3 tools/make-effect-fixtures.py --check    # writes nothing; exits 1 when either file is stale

A file is stale when its words differ from what the oracle gives now, or one of its numbers by more than 1.5e-9 (of
the number's size where that is above 1). Anything finer is not staleness but one machine's arithmetic against
another's: two C libraries may round a sine differently in its last bit, and a filter at the bottom of the range answers
that bit with 1e-10 dB. `python3 -m unittest discover -s tools/tests` runs the same check, and CI runs that.

Standard library only.
"""
from __future__ import annotations

import argparse
import math
import os
import re
import struct
import sys
import textwrap
from typing import NamedTuple

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, SCRIPT_DIR)

import effects_oracle as oracle  # noqa: E402  (the path above comes first)

APP_DIR = os.path.dirname(SCRIPT_DIR)
CPP_PATH = os.path.join("engine", "tests", "fixtures", "effect_fixtures.h")
KOTLIN_PATH = os.path.join(
    "shared", "core", "src", "commonTest", "kotlin", "audio", "tembra", "core", "effects", "EffectFixtures.kt"
)
WIDTH = 120  # the widest line written
KOTLIN_METHOD_BYTES = 48000  # a JVM method holds 65 535 bytes of code; each table is built in a method of its own
AS_WRITTEN_DB = 0.001  # how far the contract's closed formula for |H|² may be from the true level in any case, in dB
# A level in dB is written to nine decimals. A filter at the bottom of the range answers the last bit of its own
# coefficients with a change of some 1e-10 dB, and that bit is where one C library's sine differs from another's.
LEVEL_DECIMALS = 9
AGREEMENT = 1.5e-9  # two numbers agree when they differ by no more than this, taken of their size where that is above 1

# ----------------------------------------------------------------------------------------------------------------------
# The cases
# ----------------------------------------------------------------------------------------------------------------------

O = oracle  # the cases below read better with a short name

COMPRESSOR_INPUT_DB = [-60.0 + 6.0 * i for i in range(11)]  # −60…0 dB in 6 dB steps
DISTORTION_RAMP = [(i - 20) / 20.0 for i in range(41)]  # −1…1 in steps of 0.05

# One band each: (type, frequency in Hz, gain in dB, width Q, slope). The first three are a new equaliser's flat bands;
# the others spread each type over its range, down to the corners no musician would set.
BIQUAD_BANDS = [
    (O.LOW_SHELF, 100.0, 0.0, 1.0, O.SLOPE_12),
    (O.BELL, 400.0, 0.0, 1.0, O.SLOPE_12),
    (O.HIGH_SHELF, 8000.0, 0.0, 1.0, O.SLOPE_12),
    (O.BELL, 20.0, 18.0, 0.3, O.SLOPE_12),
    (O.BELL, 300.0, -2.5, 1.2, O.SLOPE_12),
    (O.BELL, 1000.0, 6.0, 1.0, O.SLOPE_12),
    (O.BELL, 1000.0, -6.0, 1.0, O.SLOPE_12),
    (O.BELL, 2500.0, 18.0, 12.0, O.SLOPE_12),
    (O.BELL, 3500.0, -18.0, 0.3, O.SLOPE_12),
    (O.BELL, 20000.0, 12.0, 1.0, O.SLOPE_12),
    (O.BELL, 20000.0, -18.0, 12.0, O.SLOPE_12),
    (O.NOTCH, 60.0, 0.0, 12.0, O.SLOPE_12),
    (O.NOTCH, 900.0, 0.0, 1.0, O.SLOPE_12),
    (O.NOTCH, 3300.0, 0.0, 0.3, O.SLOPE_12),
    (O.NOTCH, 15000.0, 0.0, 4.0, O.SLOPE_12),
    (O.LOW_SHELF, 20.0, 18.0, 1.0, O.SLOPE_12),
    (O.LOW_SHELF, 90.0, 6.0, 1.0, O.SLOPE_12),
    (O.LOW_SHELF, 250.0, -6.0, 1.0, O.SLOPE_12),
    (O.LOW_SHELF, 1000.0, -18.0, 1.0, O.SLOPE_12),
    (O.LOW_SHELF, 20000.0, 12.0, 1.0, O.SLOPE_12),
    (O.HIGH_SHELF, 20.0, -12.0, 1.0, O.SLOPE_12),
    (O.HIGH_SHELF, 1000.0, 18.0, 1.0, O.SLOPE_12),
    (O.HIGH_SHELF, 4000.0, -6.0, 1.0, O.SLOPE_12),
    (O.HIGH_SHELF, 10000.0, 2.0, 1.0, O.SLOPE_12),
    (O.HIGH_SHELF, 20000.0, -18.0, 1.0, O.SLOPE_12),
    *[(O.LOW_CUT, hz, 0.0, 1.0, slope) for slope in (O.SLOPE_12, O.SLOPE_24) for hz in (20.0, 80.0, 1000.0, 20000.0)],
    *[(O.HIGH_CUT, hz, 0.0, 1.0, slope) for slope in (O.SLOPE_12, O.SLOPE_24) for hz in (20.0, 1000.0, 12000.0, 20000.0)],
]

# Whole equalisers. No level in this table is below −100 dB, so that a rendered sine can be measured against every one
# of them; the corners that go deeper are in BIQUAD_BANDS.
EQ_CASES = [
    *O.PRESETS[O.EQ],
    (
        "Every gain at +18 dB",
        O.eq(O.band(O.LOW_SHELF, 100.0, 18.0), O.band(O.BELL, 400.0, 18.0), O.band(O.BELL, 2500.0, 18.0), O.band(O.HIGH_SHELF, 8000.0, 18.0)),
    ),
    (
        "Every gain at -18 dB",
        O.eq(O.band(O.LOW_SHELF, 100.0, -18.0), O.band(O.BELL, 400.0, -18.0), O.band(O.BELL, 2500.0, -18.0), O.band(O.HIGH_SHELF, 8000.0, -18.0)),
    ),
    (
        "Four wide Bells, Q 0.3",
        O.eq(O.band(O.BELL, 100.0, 12.0, 0.3), O.band(O.BELL, 400.0, -12.0, 0.3), O.band(O.BELL, 2500.0, 12.0, 0.3), O.band(O.BELL, 8000.0, -12.0, 0.3)),
    ),
    (
        "Four narrow Bells, Q 12",
        O.eq(O.band(O.BELL, 100.0, 18.0, 12.0), O.band(O.BELL, 400.0, -18.0, 12.0), O.band(O.BELL, 2500.0, 18.0, 12.0), O.band(O.BELL, 8000.0, -18.0, 12.0)),
    ),
    (
        "Shelves and Bells at 20 Hz and 20 kHz",
        O.eq(O.band(O.LOW_SHELF, 20.0, 18.0), O.band(O.BELL, 20.0, -18.0, 0.3), O.band(O.BELL, 20000.0, 18.0, 12.0), O.band(O.HIGH_SHELF, 20000.0, -18.0)),
    ),
    (
        "Cuts at 20 Hz and 20 kHz, 12 dB/oct",
        O.eq(band1=O.band(O.LOW_CUT, 20.0, slope=O.SLOPE_12), band4=O.band(O.HIGH_CUT, 20000.0, slope=O.SLOPE_12)),
    ),
    (
        "Cuts at 20 Hz and 20 kHz, 24 dB/oct",
        O.eq(band1=O.band(O.LOW_CUT, 20.0, slope=O.SLOPE_24), band4=O.band(O.HIGH_CUT, 20000.0, slope=O.SLOPE_24)),
    ),
    (
        "Cuts at 200 Hz and 5 kHz, 24 dB/oct, a Bell between",
        O.eq(O.band(O.LOW_CUT, 200.0, slope=O.SLOPE_24), O.band(O.BELL, 1000.0, 6.0, 2.0), O.band(O.BELL, 2500.0, 0.0), O.band(O.HIGH_CUT, 5000.0, slope=O.SLOPE_24)),
    ),
    (
        "Both cuts at 1 kHz, 12 dB/oct",
        O.eq(O.band(O.LOW_CUT, 1000.0, slope=O.SLOPE_12), O.band(O.BELL, 400.0), O.band(O.BELL, 2500.0), O.band(O.HIGH_CUT, 1000.0, slope=O.SLOPE_12)),
    ),
    (
        "Four Notches, Q 12, 1, 0.3 and 4",
        O.eq(O.band(O.NOTCH, 60.0, width=12.0), O.band(O.NOTCH, 900.0, width=1.0), O.band(O.NOTCH, 3300.0, width=0.3), O.band(O.NOTCH, 15000.0, width=4.0)),
    ),
    (
        "Settings a type does not read are ignored",
        O.eq(
            O.band(O.LOW_CUT, 80.0, gain=18.0, width=12.0, slope=O.SLOPE_12),
            O.band(O.LOW_SHELF, 200.0, gain=6.0, width=12.0, slope=O.SLOPE_24),
            O.band(O.NOTCH, 900.0, gain=-18.0, width=2.0, slope=O.SLOPE_24),
            O.band(O.HIGH_CUT, 12000.0, gain=18.0, width=0.3, slope=O.SLOPE_24),
        ),
    ),
    (
        "Every band off",
        O.eq(
            O.band(O.LOW_SHELF, 100.0, 18.0, on=False),
            O.band(O.BELL, 400.0, 18.0, on=False),
            O.band(O.NOTCH, 900.0, on=False),
            O.band(O.HIGH_CUT, 8000.0, slope=O.SLOPE_24, on=False),
        ),
    ),
    (
        "Vocal Presence with bands 2 and 4 off",
        O.eq(
            O.band(O.LOW_CUT, 90.0, slope=O.SLOPE_12),
            O.band(O.BELL, 300.0, gain=-2.5, width=1.2, on=False),
            O.band(O.BELL, 3500.0, gain=3.5, width=1.0),
            O.band(O.HIGH_SHELF, 10000.0, gain=2.0, on=False),
        ),
    ),
]

COMPRESSOR_CASES = [
    *O.PRESETS[O.COMPRESSOR],
    ("Threshold -60 dB", O.compressor(threshold=-60.0)),
    ("Threshold 0 dB", O.compressor(threshold=0.0)),
    ("Ratio 1:1", O.compressor(ratio=1.0)),
    ("Ratio 20:1", O.compressor(ratio=20.0)),
    ("Knee 0 dB", O.compressor(knee=0.0)),
    ("Knee 24 dB", O.compressor(knee=24.0)),
    ("Make-up 24 dB", O.compressor(makeup=24.0)),
    ("Attack 0.1 ms, release 10 ms", O.compressor(attack=0.1, release=10.0)),
    ("Attack 200 ms, release 2 s", O.compressor(attack=200.0, release=2000.0)),
    ("Hardest: threshold -60 dB, 20:1, knee 0 dB, make-up 24 dB", O.compressor(threshold=-60.0, ratio=20.0, knee=0.0, makeup=24.0)),
    ("Softest: threshold 0 dB, 1:1, knee 24 dB", O.compressor(threshold=0.0, ratio=1.0, knee=24.0)),
]

# The fifteen "<character>, drive <d>" cases are at Mix 100 %, Tone 20 kHz and Output 0 dB: the settings at which the
# engine's rendered ramp is compared with the curve (SC-003).
DISTORTION_CASES = [
    *O.PRESETS[O.DISTORTION],
    *[
        (f"{O.CHARACTER_NAMES[character]}, drive {drive:g}", O.distortion(character, drive=drive, tone=20000.0, mix=1.0, output=0.0))
        for character in (O.TUBE, O.TAPE, O.CLIP)
        for drive in (0.0, 0.1, 0.25, 0.5, 1.0)
    ],
    ("Mix 0", O.distortion(O.TUBE, drive=1.0, mix=0.0)),
    ("Mix 0.5", O.distortion(O.TAPE, drive=0.5, mix=0.5)),
    ("Tone 500 Hz, output -24 dB", O.distortion(O.CLIP, drive=1.0, tone=500.0, output=-24.0)),
    ("Tone 20 kHz, output +12 dB", O.distortion(O.TUBE, tone=20000.0, output=12.0)),
]

REVERB_CASES = [
    *O.PRESETS[O.REVERB],
    ("Decay 0.2 s", O.reverb(decay=0.2)),
    ("Decay 10 s", O.reverb(decay=10.0)),
    ("Pre-delay 0 ms", O.reverb(pre_delay=0.0)),
    ("Pre-delay 200 ms", O.reverb(pre_delay=200.0)),
    ("Damping 0", O.reverb(damping=0.0)),
    ("Damping 1", O.reverb(damping=1.0)),
    ("Mix 0", O.reverb(mix=0.0)),
    ("Mix 1", O.reverb(mix=1.0)),
    ("Shortest: decay 0.2 s, pre-delay 0 ms, damping 1", O.reverb(decay=0.2, pre_delay=0.0, damping=1.0)),
    ("Longest: decay 10 s, pre-delay 200 ms, damping 0, mix 1", O.reverb(decay=10.0, pre_delay=200.0, damping=0.0, mix=1.0)),
]

# (name, settings, tempo in BPM, signature). A free delay ignores the last two.
DELAY_CASES = [
    *[(name, values, 120.0, "4/4") for name, values in O.PRESETS[O.DELAY]],
    *[(f"Free {time:g} ms", O.delay(sync=False, time=time), 120.0, "4/4") for time in (1.0, 110.0, 350.0, 2000.0)],
    *[(f"{label} at 120 BPM in 4/4", O.delay(note=label), 120.0, "4/4") for label, _ in O.NOTE_VALUES],
    ("1/2 at 40 BPM in 6/8, the longest time", O.delay(note="1/2"), 40.0, "6/8"),
    ("1/4. at 40 BPM in 7/8", O.delay(note="1/4."), 40.0, "7/8"),
    ("1/8 at 240 BPM in 6/8", O.delay(note="1/8"), 240.0, "6/8"),
    ("1/16T at 240 BPM in 4/4, the shortest note", O.delay(note="1/16T"), 240.0, "4/4"),
    ("Feedback 0", O.delay(feedback=0.0), 120.0, "4/4"),
    ("Feedback 0.35, damping 0", O.delay(feedback=0.35, damping=0.0), 120.0, "4/4"),
    ("Feedback 0.95, damping 0, mix 1", O.delay(feedback=0.95, damping=0.0, mix=1.0), 120.0, "4/4"),
    ("Damping 1", O.delay(damping=1.0), 120.0, "4/4"),
    ("Mix 0", O.delay(mix=0.0), 120.0, "4/4"),
]

# (value, low, high) per axis: where a value falls between the axis's ends.
FREQUENCY_AXIS = [(hz, 20.0, 20000.0) for hz in (20.0, 100.0, 632.455532034, 1000.0, 10000.0, 20000.0)]
DECIBEL_AXIS = [
    *[(db, O.EQ_LOW_DB, O.EQ_HIGH_DB) for db in (-18.0, -12.0, 0.0, 4.2, 6.0, 18.0)],
    *[(db, O.COMPRESSOR_LOW_DB, O.COMPRESSOR_HIGH_DB) for db in (-60.0, -18.0, -3.0, 0.0)],
]
TIME_AXIS = [(seconds, 0.0, O.TIME_SPAN_SECONDS) for seconds in (0.0, 0.02, 0.2, 1.82, 3.0, 10.0, 12.0)]
BEATS_AXIS = [(beats, 0.0, O.BEATS_SPAN) for beats in (0.0, 0.25, 1.0, 2.0, 4.0, 8.0)]

# ----------------------------------------------------------------------------------------------------------------------
# Tables: the cases with what the oracle gives for them
# ----------------------------------------------------------------------------------------------------------------------

TEXT, INT, DOUBLE, FLOATS, DOUBLES, ROWS = "text", "int", "double", "floats", "doubles", "rows"


class Field(NamedTuple):
    name: str  # the member's name, the same in both files
    kind: str  # TEXT, INT, DOUBLE, FLOATS (settings), DOUBLES (results) or ROWS (rows of doubles)
    doc: str
    size: int = 0  # FLOATS, DOUBLES, ROWS: the C++ array's length; 0 where the row's type is a template over it
    width: int = 0  # ROWS: the numbers in a row
    pad: tuple = ()  # ROWS: the row that fills the C++ array where a case has fewer


class Table(NamedTuple):
    name: str  # "eqCases": `eqCases` in Kotlin, `kEqCases` in C++
    row: str  # the type of a row, "EqCase"
    doc: str  # what the table is; its first sentence is the header's line for it
    fields: tuple
    rows: list  # one dict per row, keyed by the fields' names
    declares_row: bool = True  # False where an earlier table declared the row's type
    kotlin_only: bool = False


class Series(NamedTuple):
    name: str  # "thirdOctaveHz": `thirdOctaveHz` in Kotlin, `kThirdOctaveHz` in C++
    doc: str
    values: list


class Constant(NamedTuple):
    kotlin: str
    cpp: str
    doc: str
    value: float


def band_name(band_type: int, hz: float, gain_db: float, q: float, slope: int) -> str:
    name = f"{O.BAND_TYPE_NAMES[band_type]} {hz:g} Hz"
    if band_type in (O.LOW_SHELF, O.BELL, O.HIGH_SHELF):
        name += f" {gain_db:+g} dB" if gain_db else " 0 dB"
    if band_type in (O.BELL, O.NOTCH):
        name += f" Q {q:g}"
    if band_type in (O.LOW_CUT, O.HIGH_CUT):
        name += " 24 dB/oct" if slope == O.SLOPE_24 else " 12 dB/oct"
    return name


def biquad_rows() -> list:
    rows = []
    for band_type, hz, gain_db, q, slope in BIQUAD_BANDS:
        sections = O.band_sections(band_type, hz, gain_db, q, slope)
        rows.append({
            "name": band_name(band_type, hz, gain_db, q, slope),
            "type": band_type,
            "frequency": hz,
            "gainDb": gain_db,
            "q": q,
            "slope": slope,
            "sectionCount": len(sections),
            "sections": [list(section) for section in sections],
            "levelDb": levels(sections),
        })
    return rows


def levels(sections: list) -> list:
    """The level of [sections] at the 31 frequencies, to the decimals a level can be trusted to."""
    return [round(O.level_db(sections, at), LEVEL_DECIMALS) for at in O.THIRD_OCTAVE_HZ]


def eq_rows() -> list:
    return [{"name": name, "values": values, "levelDb": levels(O.eq_sections(values))} for name, values in EQ_CASES]


def compressor_rows() -> list:
    rows = []
    for name, values in COMPRESSOR_CASES:
        threshold, ratio, _attack, _release, knee, makeup = values
        outputs = [O.compressor_out_db(in_db, threshold, ratio, knee, makeup) for in_db in COMPRESSOR_INPUT_DB]
        rows.append({"name": name, "values": values, "outputDb": outputs})
    return rows


def distortion_rows() -> list:
    rows = []
    for name, values in DISTORTION_CASES:
        character, drive, _tone, mix, _output = values
        character = int(character)
        rows.append({
            "name": name,
            "values": values,
            "gain": O.drive_gain(drive),
            "level": O.level_factor(character, drive),
            "output": [O.distortion_curve(x, character, drive, mix) for x in DISTORTION_RAMP],
        })
    return rows


def reverb_rows() -> list:
    rows = []
    for name, values in REVERB_CASES:
        decay, pre_delay, damping, mix = values
        highs = O.decay_high(decay, damping)
        ring = O.ring_curve(pre_delay, decay, mix)
        highs_ring = O.ring_curve(pre_delay, highs, mix)
        rows.append({
            "name": name,
            "values": values,
            "ringStart": O.ring_start(pre_delay),
            "ringEnd": O.ring_start(pre_delay) + decay,
            "decayHigh": highs,
            "highsEnd": O.ring_start(pre_delay) + highs,
            "ringSeconds": [seconds for seconds, _ in ring],
            "highsSeconds": [seconds for seconds, _ in highs_ring],
            "level": [level for _, level in ring],
        })
    return rows


def delay_rows() -> list:
    labels = {quarter_notes: label for label, quarter_notes in O.NOTE_VALUES}
    rows = []
    for name, values, tempo, signature in DELAY_CASES:
        sync, free_ms, quarter_notes, feedback, _damping, _ping_pong, mix = values
        beat_unit = int(signature.split("/")[1])
        time_ms = O.echo_time_ms(sync, free_ms, quarter_notes, tempo, beat_unit)
        drawn = O.echoes(time_ms, feedback, mix)
        rows.append({
            "name": name,
            "values": values,
            "note": labels[quarter_notes],
            "tempoBpm": tempo,
            "signature": signature,
            "beatUnit": beat_unit,
            "beats": O.note_beats(quarter_notes, beat_unit),
            "timeMs": time_ms,
            "echoCount": len(drawn),
            "echoMs": [at for at, _ in drawn],
            "echoHeight": [height for _, height in drawn],
        })
    return rows


def axis_rows(points: list, position) -> list:
    return [{"value": value, "low": low, "high": high, "position": position(value, low, high)} for value, low, high in points]


def constants() -> list:
    return [
        Constant("SAMPLE_RATE", "kEffectSampleRate", "The rate every table is computed at, in Hz.", O.RATE),
        Constant(
            "LEVEL_FLOOR_DB",
            "kEffectLevelFloorDb",
            "No level in dB is written below this: a deeper one (far below a cut, the centre of a notch) reads as this.",
            O.LEVEL_FLOOR_DB,
        ),
    ]


def build() -> list:
    """Every series and table, in the order both files give them."""
    preset_fields = (
        Field("name", TEXT, "The preset's name as the menu shows it."),
        Field("values", FLOATS, "Its settings in the ABI's parameter order (the header lists it)."),
    )
    axis_fields = (
        Field("value", DOUBLE, "A value on the axis."),
        Field("low", DOUBLE, "The value at the axis's start, position 0."),
        Field("high", DOUBLE, "The value at the axis's end, position 1."),
        Field("position", DOUBLE, "Where [value] falls, 0 to 1."),
    )
    presets = "{0}'s presets in the menu's order (FR-061), \"Default\" first: {1} values each."
    return [
        Series("thirdOctaveHz", "The 31 nominal third-octave frequencies from 20 Hz to 20 kHz: where every `levelDb` is taken.", list(O.THIRD_OCTAVE_HZ)),
        Series("cutSectionQ12dB", "The Q of the one Butterworth section of a Low cut or High cut at 12 dB/oct, the contract's four-decimal figure.", list(O.BUTTERWORTH_Q[O.SLOPE_12])),
        Series("cutSectionQ24dB", "The Q of the two sections at 24 dB/oct, in processing order.", list(O.BUTTERWORTH_Q[O.SLOPE_24])),
        Table(
            "biquadCases",
            "BiquadCase",
            "One equaliser band each, every type over its range: the cookbook coefficients of its one or two sections at "
            "48 kHz and its level at the 31 frequencies. The band's settings are doubles here, and the coefficients are "
            "computed from exactly these, so an implementation in double precision agrees within 1e-9.",
            (
                Field("name", TEXT, "What the band is."),
                Field("type", INT, "0 Low cut, 1 Low shelf, 2 Bell, 3 Notch, 4 High shelf, 5 High cut."),
                Field("frequency", DOUBLE, "Hz."),
                Field("gainDb", DOUBLE, "dB; read by Low shelf, Bell and High shelf only."),
                Field("q", DOUBLE, "The width; read by Bell and Notch only (the cuts' Q are [cutSectionQ12dB] and [cutSectionQ24dB])."),
                Field("slope", INT, "0 = 12 dB/oct, 1 = 24 dB/oct; read by the cuts only."),
                Field("sectionCount", INT, "1, or 2 for a cut at 24 dB/oct."),
                Field(
                    "sections",
                    ROWS,
                    "One row per section in processing order: b0, b1, b2, a1, a2, the cookbook's coefficients divided by "
                    "its a0 (y = b0·x + b1·x1 + b2·x2 − a1·y1 − a2·y2). The C++ array always has two rows; one that is "
                    "not used is the pass-through 1, 0, 0, 0, 0.",
                    size=2,
                    width=5,
                    pad=(1.0, 0.0, 0.0, 0.0, 0.0),
                ),
                Field("levelDb", DOUBLES, "The band's level at each of [thirdOctaveHz]: its sections' magnitudes multiplied, in dB.", size=31),
            ),
            biquad_rows(),
        ),
        Table(
            "eqCases",
            "EqCase",
            "Whole equalisers: the default, the five presets, the ends of every setting. The level is that of every "
            "band that is on, multiplied; none here is below −100 dB, so a rendered sine can be measured against each.",
            (
                Field("name", TEXT, "What the case is; a preset's case carries the preset's name."),
                Field("values", FLOATS, "The 24 settings: band b's setting n at 6·b + n.", size=24),
                Field("levelDb", DOUBLES, "The level change in dB at each of [thirdOctaveHz].", size=31),
            ),
            eq_rows(),
        ),
        Series("compressorInputDb", "The eleven steady input levels of [compressorCases]: −60 to 0 dB in steps of 6 dB.", COMPRESSOR_INPUT_DB),
        Table(
            "compressorCases",
            "CompressorCase",
            "Compressors: the default, the four presets, the ends of every setting, with the gain computer's steady "
            "level out for each input level. Attack and release change how fast that level is reached, not the level.",
            (
                Field("name", TEXT, "What the case is."),
                Field("values", FLOATS, "The six settings.", size=6),
                Field("outputDb", DOUBLES, "The level out in dB, make-up included, for each of [compressorInputDb].", size=11),
            ),
            compressor_rows(),
        ),
        Series("distortionRampIn", "The 41 input samples of [distortionCases]: −1 to 1 in steps of 0.05.", DISTORTION_RAMP),
        Table(
            "distortionCases",
            "DistortionCase",
            "Distortions: the default, the four presets, the ends of every setting, and the three characters at Drive "
            "0, 0.1, 0.25, 0.5 and 1 with Mix 1, Tone 20 kHz and Output 0 dB (named \"Tube, drive 0.25\" and so on: "
            "the cases a rendered ramp is compared with). The output is the plot's curve: Tone and Output are not "
            "applied.",
            (
                Field("name", TEXT, "What the case is."),
                Field("values", FLOATS, "The five settings.", size=5),
                Field("gain", DOUBLE, "g, the gain into the shaper: 10^(30·drive/20)."),
                Field("level", DOUBLE, "k, the level factor that keeps a −12 dB tone's peak-to-peak; 1 at Drive 0."),
                Field("output", DOUBLES, "out = (1 − mix)·in + mix·k·S(g·in) for each `in` of [distortionRampIn].", size=41),
            ),
            distortion_rows(),
        ),
        Table(
            "reverbCases",
            "ReverbCase",
            "Reverbs: the default, the four presets, the ends of every setting, with the ring the plot draws. The ring "
            "runs from the pre-delay to the pre-delay plus Decay and the highs' fainter curve from the same start to "
            "the start plus [ReverbCase.decayHigh]; each has 24 points, evenly spaced in time, and the two curves have "
            "the same level at their i-th points.",
            (
                Field("name", TEXT, "What the case is."),
                Field("values", FLOATS, "The four settings: decay in seconds, pre-delay in milliseconds, damping, mix.", size=4),
                Field("ringStart", DOUBLE, "Where the ring begins, in seconds: the pre-delay."),
                Field("ringEnd", DOUBLE, "Where the ring has fallen by 60 dB, in seconds: [ringStart] plus Decay."),
                Field("decayHigh", DOUBLE, "The highs' decay in seconds: decay·(1 − 0.85·damping), never under 0.1."),
                Field("highsEnd", DOUBLE, "Where the highs' curve ends, in seconds: [ringStart] plus [decayHigh]."),
                Field("ringSeconds", DOUBLES, "The times of the ring's 24 points, from [ringStart] to [ringEnd].", size=24),
                Field("highsSeconds", DOUBLES, "The times of the highs' 24 points, from [ringStart] to [highsEnd].", size=24),
                Field("level", DOUBLES, "The linear level of both curves at their i-th point, mix·10^(−3·i/23): Mix at the start, a thousandth of it at the end.", size=24),
            ),
            reverb_rows(),
        ),
        Table(
            "delayCases",
            "DelayCase",
            "Delays: the default, the four presets, the ends of every setting, each of the ten note values, tempos of "
            "40 and 240 BPM and signatures that count eighths, with the echoes the plot draws: echo n (1 to 6) at "
            "n·time with the height mix·feedback^(n − 1), left out from the first that falls below 0.001.",
            (
                Field("name", TEXT, "What the case is."),
                Field("values", FLOATS, "The seven settings; index 2 is the note value in quarter notes.", size=7),
                Field("note", TEXT, "The label of the note value at index 2, one of [noteValues]."),
                Field("tempoBpm", DOUBLE, "The project's tempo: beats of the signature's unit per minute."),
                Field("signature", TEXT, "The project's time signature."),
                Field("beatUnit", INT, "What the signature counts: 4 for quarters, 8 for eighths."),
                Field("beats", DOUBLE, "The note value in the project's beats, the figure the engine takes at index 2: quarter notes × beatUnit / 4."),
                Field("timeMs", DOUBLE, "The time between echoes in milliseconds: beats × 60 000 / tempoBpm while Sync is on, the free time otherwise."),
                Field("echoCount", INT, "How many echoes are drawn, 0 to 6."),
                Field("echoMs", DOUBLES, "The echoes' times in milliseconds (in C++ the entries from [echoCount] on are 0).", size=6),
                Field("echoHeight", DOUBLES, "The echoes' linear heights (in C++ the entries from [echoCount] on are 0).", size=6),
            ),
            delay_rows(),
        ),
        *[
            Table(
                name,
                "PresetRow",
                presets.format(O.EFFECT_NAMES[kind], len(O.default_of(kind))),
                preset_fields,
                [{"name": preset, "values": values} for preset, values in O.PRESETS[kind]],
                declares_row=kind == O.DISTORTION,
            )
            for name, kind in (
                ("distortionPresets", O.DISTORTION),
                ("eqPresets", O.EQ),
                ("compressorPresets", O.COMPRESSOR),
                ("reverbPresets", O.REVERB),
                ("delayPresets", O.DELAY),
            )
        ],
        Table(
            "noteValues",
            "NoteValueRow",
            "The delay's ten note values in the contract's order: the plain four, the dotted three, the triplet three.",
            (
                Field("label", TEXT, "The label, also the document's value: a dot marks the dotted form, T the triplet."),
                Field("quarterNotes", DOUBLE, "The length in quarter notes; its nearest 32-bit value is what index 2 of a delay's `values` holds."),
            ),
            [{"label": label, "quarterNotes": quarter_notes} for label, quarter_notes in O.NOTE_VALUES],
        ),
        Table(
            "frequencyAxis",
            "AxisPoint",
            "The equaliser plot's pitch axis: position = log10(value / 20) / 3.",
            axis_fields,
            axis_rows(FREQUENCY_AXIS, lambda value, low, high: O.frequency_x(value)),
            kotlin_only=True,
        ),
        Table(
            "decibelAxis",
            "AxisPoint",
            "A level axis, linear in dB: position = (value − low) / (high − low); the equaliser's runs from −18 to 18 dB, the compressor's two from −60 to 0 dB.",
            axis_fields,
            axis_rows(DECIBEL_AXIS, O.decibel_y),
            declares_row=False,
            kotlin_only=True,
        ),
        Table(
            "timeAxis",
            "AxisPoint",
            "The time axis of the reverb's plot and of a free delay's, in seconds: position = sqrt(value / 12).",
            axis_fields,
            axis_rows(TIME_AXIS, lambda value, low, high: O.time_x(value, high)),
            declares_row=False,
            kotlin_only=True,
        ),
        Table(
            "beatsAxis",
            "AxisPoint",
            "The axis of a delay in time with the project, in beats: position = sqrt(value / 8).",
            axis_fields,
            axis_rows(BEATS_AXIS, lambda value, low, high: O.beats_x(value, high)),
            declares_row=False,
            kotlin_only=True,
        ),
    ]


def verify(items: list) -> None:
    """Refuses a list of cases that would make a fixture a trap for its readers."""
    tables = {item.name: item for item in items if isinstance(item, Table)}
    for table in tables.values():
        names = [row[table.fields[0].name] for row in table.rows if table.fields[0].kind == TEXT]
        if len(set(names)) != len(names):
            raise SystemExit(f"{table.name}: two rows share a name")
    for kind, name in ((O.EQ, "eqCases"), (O.COMPRESSOR, "compressorCases"), (O.DISTORTION, "distortionCases"), (O.REVERB, "reverbCases"), (O.DELAY, "delayCases")):
        ranges = O.RANGES[kind]
        for row in tables[name].rows:
            for index, value in enumerate(row["values"]):
                limits = ranges[index % len(ranges)]
                if not limits.low <= value <= limits.high:
                    raise SystemExit(f"{name}, {row['name']}: {limits.name} {value} is outside {limits.low}…{limits.high}")
    for row in tables["eqCases"].rows:
        if min(row["levelDb"]) < -100.0:
            raise SystemExit(f"eqCases, {row['name']}: a level below −100 dB cannot be measured on a rendered sine")
    filters = [(row["name"], O.band_sections(row["type"], row["frequency"], row["gainDb"], row["q"], row["slope"])) for row in tables["biquadCases"].rows]
    filters += [(row["name"], O.eq_sections(row["values"])) for row in tables["eqCases"].rows]
    for name, sections in filters:
        for hz in O.THIRD_OCTAVE_HZ:
            if abs(O.level_db_as_written(sections, hz) - O.level_db(sections, hz)) > AS_WRITTEN_DB:
                raise SystemExit(f"{name}: the contract's closed formula is more than {AS_WRITTEN_DB} dB out at {hz:g} Hz")
    notches = [row["frequency"] for row in tables["biquadCases"].rows if row["type"] == O.NOTCH]
    notches += [band.hz for row in tables["eqCases"].rows for band in O.bands_of(row["values"]) if band.type == O.NOTCH]
    if set(notches) & set(O.THIRD_OCTAVE_HZ):
        raise SystemExit("a notch sits on one of the 31 frequencies: its level there is silence, which no test can compare")
    for row in tables["delayCases"].rows:
        mix, feedback = row["values"][6], row["values"][3]
        for n in range(1, O.MAX_ECHOES + 1):
            height = mix * feedback ** (n - 1)
            if 0.999 * O.ECHO_FLOOR < height < 1.001 * O.ECHO_FLOOR:
                raise SystemExit(f"delayCases, {row['name']}: echo {n} is at the floor; single precision could drop or keep it")


# ----------------------------------------------------------------------------------------------------------------------
# Numbers as text
# ----------------------------------------------------------------------------------------------------------------------


def double_text(value: float) -> str:
    """A result: twelve significant digits, always with a decimal point, valid in both languages. A number smaller
    than 1e-12 is rounding noise and is written as 0.0."""
    if not math.isfinite(value):
        raise ValueError(f"{value} is not a number a fixture can hold")
    if abs(value) < 1e-12:
        return "0.0"
    mantissa, _, exponent = ("%.12g" % value).partition("e")
    if "." not in mantissa:
        mantissa += ".0"
    return mantissa + (f"e{int(exponent)}" if exponent else "")


def single(value: float) -> float:
    """The 32-bit float nearest to [value]: what the ABI carries."""
    return struct.unpack("<f", struct.pack("<f", value))[0]


def float_text(value: float) -> str:
    """A setting: the shortest decimal that reads back as the same 32-bit float, with the `f` both languages take."""
    target = single(value)
    text = repr(target)
    for digits in range(1, 10):
        text = "%.*g" % (digits, target)
        if single(float(text)) == target:
            break
    if "e" in text:
        text = ("%.10f" % float(text)).rstrip("0")
    if "." not in text:
        text += "."
    if text.endswith("."):
        text += "0"
    if single(float(text)) != target:
        raise ValueError(f"{value} has no short decimal form")
    return text + "f"


def quoted(text: str) -> str:
    if not text.isascii() or '"' in text or "\\" in text or "$" in text:
        raise ValueError(f"{text!r} cannot be written as a string in both languages")
    return f'"{text}"'


def wrapped(items: list, indent: int, closing: int = 1) -> list:
    """The items, comma-separated, on as few lines as fit between [indent] and WIDTH, each leaving room for the
    [closing] characters that may follow it (a comma; in C++ the braces that end the array)."""
    lines, line = [], ""
    for item in items:
        if line and indent + len(line) + 2 + len(item) + closing > WIDTH:
            lines.append(line + ",")
            line = item
        else:
            line = f"{line}, {item}" if line else item
    return lines + [line] if line else lines


def paragraph(text: str, prefix: str) -> list:
    """[text] wrapped to WIDTH, every line starting with [prefix]."""
    return [(prefix + line).rstrip() for line in textwrap.wrap(text, WIDTH - len(prefix), break_long_words=False, break_on_hyphens=False)]


# ----------------------------------------------------------------------------------------------------------------------
# The header both files share
# ----------------------------------------------------------------------------------------------------------------------

PARAMETERS = [
    "Distortion (kind 1), five: 0 character (0 Tube, 1 Tape, 2 Clip); 1 drive, 0 to 1; 2 tone in Hz; 3 mix, 0 to 1; 4 output in dB.",
    "Parametric EQ (kind 2), twenty-four: band b (0 to 3) has its setting n at 6·b + n: 0 on (0 or 1); 1 type (0 Low cut, "
    "1 Low shelf, 2 Bell, 3 Notch, 4 High shelf, 5 High cut); 2 frequency in Hz; 3 gain in dB; 4 width (Q); 5 slope "
    "(0 = 12 dB/oct, 1 = 24 dB/oct).",
    "Compressor (kind 3), six: 0 threshold in dB; 1 ratio; 2 attack in ms; 3 release in ms; 4 knee in dB; 5 make-up in dB.",
    "Reverb (kind 4), four: 0 decay in s; 1 pre-delay in ms; 2 damping, 0 to 1; 3 mix, 0 to 1.",
    "Delay (kind 5), seven: 0 sync (0 or 1); 1 the free time in ms; 2 the note value; 3 feedback, 0 to 0.95; 4 damping, "
    "0 to 1; 5 ping-pong (0 or 1); 6 mix, 0 to 1. Index 2 is written here in quarter notes (1/4 = 1, 1/8T = 1/3). The "
    "engine takes it in the project's beats, which is twice that where the signature counts eighths: every delay case "
    "gives its signature and that figure as `beats`.",
]

READING = [
    "`values` are an effect's settings in the ABI's parameter order (below), as the `float`s the engine receives and "
    "Kotlin's `values()` returns. Choices are numbers too: 0 or 1 for a switch, the index of a character or a band type.",
    "Every expected number is computed in double precision from the settings' decimal figures (0.35, not the 32-bit "
    "value nearest to it) and written with twelve significant digits, a level in dB with nine decimals. An "
    "implementation that works on `float` settings "
    "therefore agrees to about seven digits: where the contract says \"exact\" (the reverb's times, the delay's echoes), "
    "compare to that precision.",
    "Levels are in dB unless a field says linear; times are in the unit their name carries.",
    "A `levelDb` is the response of the coefficients themselves, |H|² on the unit circle in dB, never written below "
    "−120 dB. The contract's closed formula for |H|², evaluated as it is written in double precision, gives every "
    "level of these tables within 0.001 dB. It loses precision where a narrow band sits at the very bottom of the "
    "range (0.14 dB for a Bell of Q 12 at 20 Hz) and cannot be carried in single precision; no case here goes there.",
    "A case's `name` says what it is; a preset's case is named as the preset.",
]


REFERENCE = re.compile(r"\[([\w.]+)\]")  # "[eqCases]", "[ringStart]": a table or a member named in a description


def header(items: list, twin: str, table_name) -> list:
    """The description at the top of a fixture file, as plain paragraphs and bullets ("- …"); [table_name] gives a
    table's name in the file's language."""
    lines = [
        "The effects' expected numbers (feature 013): what tools/effects_oracle.py, the readable statement of "
        "specs/013-track-effects/contracts/effect-dsp.md, gives for a fixed list of cases at 48 kHz.",
        "",
        "GENERATED by tools/make-effect-fixtures.py: do not edit. To change a number, change the contract and the oracle, "
        "then run `python3 tools/make-effect-fixtures.py` from app/ and commit both files; `python3 -m unittest discover "
        f"-s tools/tests` (and CI with it) fails while either is stale. The twin of this file is {twin}",
        "",
        "How to read it:",
        *["- " + line for line in READING],
        "",
        "Parameter order (contracts/effect-dsp.md, \"Settings\"):",
        *["- " + line for line in PARAMETERS],
        "",
        "Tables:",
    ]
    for item in items:
        if isinstance(item, Constant):
            continue
        first_sentence = item.doc.split(": ")[0].split(". ")[0].rstrip(".")
        first_sentence = REFERENCE.sub(lambda match: "`" + table_name(match.group(1)) + "`", first_sentence)
        count = len(item.values) if isinstance(item, Series) else len(item.rows)
        lines.append(f"- `{table_name(item.name)}` ({count}): {first_sentence}.")
    return lines


def comment_lines(lines: list, prefix: str) -> list:
    """Paragraphs and bullets as comment lines; a bullet's later lines are indented under its text."""
    out = []
    for line in lines:
        if not line:
            out.append(prefix.rstrip())
        elif line.startswith("- "):
            first, *rest = textwrap.wrap(line, WIDTH - len(prefix), subsequent_indent="  ", break_long_words=False, break_on_hyphens=False)
            out += [prefix + first] + [prefix + more for more in rest]
        else:
            out += paragraph(line, prefix)
    return out


# ----------------------------------------------------------------------------------------------------------------------
# Kotlin
# ----------------------------------------------------------------------------------------------------------------------

KOTLIN_TYPES = {TEXT: "String", INT: "Int", DOUBLE: "Double", FLOATS: "FloatArray", DOUBLES: "DoubleArray", ROWS: "Array<DoubleArray>"}

# What a row's type is where several tables share it.
SHARED_ROWS = {
    "PresetRow": "A row of the five preset tables.",
    "AxisPoint": "A row of the four axis tables: where a value falls on a plot's axis.",
}


def kotlin_array(call: str, items: list, indent: int, lead: int = 0) -> str:
    """`call(items)`: on one line where it fits after the [lead] characters already on a line indented by [indent],
    otherwise with the items wrapped one level deeper."""
    one_line = f"{call}({', '.join(items)})"
    if indent + lead + len(one_line) + 1 <= WIDTH:
        return one_line
    body = "\n".join(" " * (indent + 4) + line for line in wrapped(items, indent + 4))
    return f"{call}(\n{body},\n{' ' * indent})"


def kotlin_value(field: Field, value, indent: int, lead: int = 0) -> str:
    if field.kind == TEXT:
        return quoted(value)
    if field.kind == INT:
        return str(int(value))
    if field.kind == DOUBLE:
        return double_text(value)
    if field.kind == FLOATS:
        return kotlin_array("floatArrayOf", [float_text(v) for v in value], indent, lead)
    if field.kind == DOUBLES:
        return kotlin_array("doubleArrayOf", [double_text(v) for v in value], indent, lead)
    rows = [kotlin_array("doubleArrayOf", [double_text(v) for v in row], indent + 4) for row in value]
    body = "".join(f"{' ' * (indent + 4)}{row},\n" for row in rows)
    return f"arrayOf(\n{body}{' ' * indent})"


def kotlin_row(table: Table, row: dict) -> list:
    """One row as a constructor call with named arguments: on one line where the row is a few plain values."""
    if all(field.kind in (TEXT, INT, DOUBLE) for field in table.fields):
        arguments = ", ".join(f"{field.name} = {kotlin_value(field, row[field.name], 8)}" for field in table.fields)
        if 8 + len(table.row) + len(arguments) + 3 <= WIDTH:
            return [f"        {table.row}({arguments}),"]
    lines = [f"        {table.row}("]
    for field in table.fields:
        lines.append(f"            {field.name} = {kotlin_value(field, row[field.name], 12, len(field.name) + 3)},")
    return lines + ["        ),"]


def kotlin_doc(text: str, indent: int) -> list:
    pad = " " * indent
    lines = paragraph(text, pad + " * ")
    if len(lines) == 1 and len(lines[0]) + 4 <= WIDTH:
        return [f"{pad}/** {text} */"]
    return [f"{pad}/**", *lines, f"{pad} */"]


def kotlin_code_bytes(table: Table) -> int:
    """A rough count of the bytes of JVM code that build [table]: nine per number, sixty per row."""
    numbers = 0
    for row in table.rows:
        for field in table.fields:
            value = row[field.name]
            if field.kind in (FLOATS, DOUBLES):
                numbers += len(value)
            elif field.kind == ROWS:
                numbers += sum(len(inner) for inner in value)
            else:
                numbers += 1
    return 9 * numbers + 60 * len(table.rows)


def kotlin_text(items: list) -> str:
    out = [
        "// GENERATED by tools/make-effect-fixtures.py from tools/effects_oracle.py: do not edit (run the tool from app/).",
        "package audio.tembra.core.effects",
        "",
        "/**",
        *comment_lines(
            header(
                items,
                "`engine/tests/fixtures/effect_fixtures.h`, the same numbers for the engine's tests: each table there has "
                "this one's name behind a `k` (`eqCases` is `kEqCases`), and the plots' four axis tables are left out.",
                lambda name: name,
            ),
            " * ",
        ),
        " *",
        *comment_lines(
            [
                "Kotlin standard library only, so that it compiles before the effect model exists. Each table is built in "
                "a function of its own because a JVM method holds at most 64 KB of code.",
            ],
            " * ",
        ),
        " */",
        "internal object EffectFixtures {",
    ]
    for item in items:
        if isinstance(item, Constant):
            out += kotlin_doc(item.doc, 4)
            out += [f"    const val {item.kotlin}: Double = {double_text(item.value)}", ""]
        elif isinstance(item, Series):
            declaration = f"val {item.name}: DoubleArray = "
            out += kotlin_doc(item.doc, 4)
            out += ["    " + declaration + kotlin_array("doubleArrayOf", [double_text(v) for v in item.values], 4, len(declaration)), ""]
        else:
            if kotlin_code_bytes(item) > KOTLIN_METHOD_BYTES:
                raise SystemExit(f"{item.name} is too large for one JVM method: split the table")
            if item.declares_row:
                out += kotlin_doc(SHARED_ROWS.get(item.row, f"A row of [{item.name}]."), 4)
                out.append(f"    class {item.row}(")
                for field in item.fields:
                    out += kotlin_doc(field.doc, 8)
                    out.append(f"        val {field.name}: {KOTLIN_TYPES[field.kind]},")
                out += ["    )", ""]
            builder = "build" + item.name[0].upper() + item.name[1:]
            out += kotlin_doc(item.doc, 4)
            out += [f"    val {item.name}: Array<{item.row}> = {builder}()", ""]
            out.append(f"    private fun {builder}(): Array<{item.row}> = arrayOf(")
            for row in item.rows:
                out += kotlin_row(item, row)
            out += ["    )", ""]
    out[-1] = "}"
    return "\n".join(out) + "\n"

# ----------------------------------------------------------------------------------------------------------------------
# C++
# ----------------------------------------------------------------------------------------------------------------------


def cpp_name(name: str) -> str:
    """A table's name in C++: `eqCases` is `kEqCases`."""
    return "k" + name[0].upper() + name[1:]


def cpp_references(text: str, tables: set) -> str:
    """A description's "[name]" as C++ reads it: a table by its C++ name, a member as it is."""

    def named(match) -> str:
        name = match.group(1)
        return "`" + (cpp_name(name) if name in tables else name.replace(".", "::")) + "`"

    return REFERENCE.sub(named, text)


def cpp_type(field: Field) -> str:
    size = str(field.size) if field.size else "N"
    if field.kind == TEXT:
        return "std::string_view"
    if field.kind == INT:
        return "int"
    if field.kind == DOUBLE:
        return "double"
    if field.kind == FLOATS:
        return f"std::array<float, {size}>"
    if field.kind == DOUBLES:
        return f"std::array<double, {size}>"
    return f"std::array<std::array<double, {field.width}>, {size}>"


def cpp_array(items: list, indent: int) -> str:
    """`{{items}}`, a std::array's initialiser, starting at column [indent]: on one line where it fits, otherwise
    wrapped under its first item."""
    one_line = "{{" + ", ".join(items) + "}}"
    if indent + len(one_line) + 1 <= WIDTH:
        return one_line
    lines = wrapped(items, indent + 2, closing=5)
    return "{{" + ("\n" + " " * (indent + 2)).join(lines) + "}}"


def cpp_value(field: Field, value, indent: int) -> str:
    if field.kind == TEXT:
        return quoted(value)
    if field.kind == INT:
        return str(int(value))
    if field.kind == DOUBLE:
        return double_text(value)
    if field.kind == FLOATS:
        if field.size and len(value) != field.size:
            raise ValueError(f"{field.name}: {len(value)} settings where {field.size} are due")
        return cpp_array([float_text(v) for v in value], indent)
    if field.kind == DOUBLES:
        padded = list(value) + [0.0] * (field.size - len(value))
        return cpp_array([double_text(v) for v in padded], indent)
    padded = [list(row) for row in value] + [list(field.pad)] * (field.size - len(value))
    return cpp_array([cpp_array([double_text(v) for v in row], indent + 2) for row in padded], indent)


def cpp_row(table: Table, row: dict) -> list:
    """One row as an aggregate, each member behind a comment with its name: on one line where the row is a few plain
    values."""
    if all(field.kind in (TEXT, INT, DOUBLE) for field in table.fields):
        members = ", ".join(f"/* {field.name} */ {cpp_value(field, row[field.name], 4)}" for field in table.fields)
        if 4 + len(members) + 3 <= WIDTH:
            return ["    {" + members + "},"]
    lines = ["    {"]
    for field in table.fields:
        lines.append(f"        /* {field.name} */ {cpp_value(field, row[field.name], 8 + len(field.name) + 7)},")
    return lines + ["    },"]


def cpp_doc(text: str, indent: int, tables: set) -> list:
    pad = " " * indent
    text = cpp_references(text, tables)
    lines = paragraph(text, pad + " * ")
    if len(lines) == 1 and len(lines[0]) + 4 <= WIDTH:
        return [f"{pad}/** {text} */"]
    return [f"{pad}/**", *lines, f"{pad} */"]


def cpp_text(items: list) -> str:
    items = [item for item in items if not (isinstance(item, Table) and item.kotlin_only)]
    tables = {item.name for item in items if not isinstance(item, Constant)}
    out = [
        "// GENERATED by tools/make-effect-fixtures.py from tools/effects_oracle.py: do not edit (run the tool from app/).",
        "//",
        *comment_lines(
            header(
                items,
                "`shared/core/src/commonTest/kotlin/audio/tembra/core/effects/EffectFixtures.kt`, the same numbers for the "
                "plots' tests: each table there has this one's name without the `k` (`kEqCases` is `eqCases`), and four "
                "tables for the plots' axes are added.",
                cpp_name,
            ),
            "// ",
        ),
        "//",
        *comment_lines(
            [
                "Header-only, standard library only. In C++ an array has one length for every row of a table: a row with "
                "fewer entries carries a count, and the fields say what fills the rest.",
            ],
            "// ",
        ),
        "#ifndef TEMBRA_TESTS_FIXTURES_EFFECT_FIXTURES_H",
        "#define TEMBRA_TESTS_FIXTURES_EFFECT_FIXTURES_H",
        "",
        "#include <array>",
        "#include <cstddef>",
        "#include <string_view>",
        "",
        "namespace tembra::fixtures {",
        "",
    ]
    for item in items:
        if isinstance(item, Constant):
            out += cpp_doc(item.doc, 0, tables)
            out += [f"inline constexpr double {item.cpp} = {double_text(item.value)};", ""]
        elif isinstance(item, Series):
            declaration = f"inline constexpr std::array<double, {len(item.values)}> {cpp_name(item.name)}"
            texts = [double_text(v) for v in item.values]
            out += cpp_doc(item.doc, 0, tables)
            if len(declaration) + len(", ".join(texts)) + 5 <= WIDTH:
                out.append(declaration + "{{" + ", ".join(texts) + "}};")
            else:
                out += [declaration + "{{", *["    " + line for line in wrapped(texts, 4)], "}};"]
            out.append("")
        else:
            # A row type whose settings array has no fixed length is a template over it: the preset tables' row.
            generic = any(field.kind == FLOATS and not field.size for field in item.fields)
            if item.declares_row:
                row_doc = SHARED_ROWS.get(item.row, f"A row of [{item.name}].")
                out += cpp_doc(row_doc + (" N is the number of the effect's settings." if generic else ""), 0, tables)
                if generic:
                    out.append("template <std::size_t N>")
                out.append(f"struct {item.row} {{")
                for field in item.fields:
                    out += cpp_doc(field.doc, 4, tables)
                    out.append(f"    {cpp_type(field)} {field.name};")
                out += ["};", ""]
            row_type = f"{item.row}<{len(item.rows[0]['values'])}>" if generic else item.row
            out += cpp_doc(item.doc, 0, tables)
            out.append(f"inline constexpr std::array<{row_type}, {len(item.rows)}> {cpp_name(item.name)}{{{{")
            for row in item.rows:
                out += cpp_row(item, row)
            out += ["}};", ""]
    out += ["}  // namespace tembra::fixtures", "", "#endif  // TEMBRA_TESTS_FIXTURES_EFFECT_FIXTURES_H"]
    return "\n".join(out) + "\n"


# ----------------------------------------------------------------------------------------------------------------------
# Writing and checking
# ----------------------------------------------------------------------------------------------------------------------

NUMBER = re.compile(r"-?\d+\.\d+(?:e-?\d+)?")


def same(old: str, new: str) -> bool:
    """True when two fixture texts say the same: the same words and the same numbers, where two numbers are the same
    when they agree within AGREEMENT. Where the lines break does not count: a number that ends in a zero is written
    shorter, which moves the breaks after it."""
    if " ".join(NUMBER.sub("#", old).split()) != " ".join(NUMBER.sub("#", new).split()):
        return False
    were, are = NUMBER.findall(old), NUMBER.findall(new)
    if len(were) != len(are):
        return False
    for was, now in zip(were, are):
        a, b = float(was), float(now)
        if abs(a - b) > AGREEMENT * max(1.0, abs(a), abs(b)):
            return False
    return True


def outputs() -> dict:
    """The two files' texts by their path under app/."""
    items = constants() + build()
    verify(items)
    return {CPP_PATH: cpp_text(items), KOTLIN_PATH: kotlin_text(items)}


def stale(root: str = APP_DIR, texts: dict | None = None) -> list:
    """The paths under [root] whose file is missing or no longer what the oracle gives ([texts], or outputs())."""
    paths = []
    for path, text in (texts or outputs()).items():
        try:
            with open(os.path.join(root, path), encoding="utf-8") as existing:
                if not same(existing.read(), text):
                    paths.append(path)
        except FileNotFoundError:
            paths.append(path)
    return paths


def main(argv: list) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="write nothing; exit 1 when either file is stale")
    parser.add_argument("--root", default=APP_DIR, help="the directory that stands for app/ (the tool's own tests)")
    args = parser.parse_args(argv)
    texts = outputs()
    waiting = stale(args.root, texts)
    if args.check:
        for path in waiting:
            print(f"stale: {path} (run `python3 tools/make-effect-fixtures.py` from app/ and commit the result)")
        return 1 if waiting else 0
    for path, text in texts.items():
        if path in waiting:
            target = os.path.join(args.root, path)
            os.makedirs(os.path.dirname(target), exist_ok=True)
            with open(target, "w", encoding="utf-8", newline="\n") as file:
                file.write(text)
            print("wrote " + path)
        else:
            print("up to date: " + path)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
