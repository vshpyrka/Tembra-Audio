#!/usr/bin/env python3
"""Write automation's fixtures from the oracle (feature 015, research R4;
specs/015-automation/contracts/automation-sound-and-timing.md §5).

Evaluates tools/automation_oracle.py for a fixed list of curves and bends and writes the two generated, checked-in files
that the engine's and the core's tests compare with:

    engine/tests/fixtures/automation_fixtures.h                                             C++, namespace tembra::fixtures
    shared/core/src/commonTest/kotlin/audio/tembra/core/automation/AutomationFixtures.kt    Kotlin, object AutomationFixtures

Both hold the same tables under the same names; each file's header describes them. Run it after a change to the oracle,
to a law, to a scale's range or to the list of cases below, and commit the two files with the change.

    python3 tools/make-automation-fixtures.py            # from app/: writes each file that is stale
    python3 tools/make-automation-fixtures.py --check    # writes nothing; exits 1 when either file is stale

A file is stale when its words differ from what the oracle gives now, or one of its numbers by more than 1.5e-9 (of the
number's size where that is above 1): anything finer is one machine's arithmetic against another's, as for the effects'
fixtures. `python3 -m unittest discover -s tools/tests` runs the same check, and CI runs that.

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
from typing import NamedTuple, Optional

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, SCRIPT_DIR)

import automation_oracle as oracle  # noqa: E402  (the path above comes first)

APP_DIR = os.path.dirname(SCRIPT_DIR)
CPP_PATH = os.path.join("engine", "tests", "fixtures", "automation_fixtures.h")
KOTLIN_PATH = os.path.join(
    "shared", "core", "src", "commonTest", "kotlin", "audio", "tembra", "core", "automation", "AutomationFixtures.kt"
)
WIDTH = 120  # the widest line written
AGREEMENT = 1.5e-9  # two numbers agree when they differ by no more than this, taken of their size where that is above 1
TRAVEL = 1e-4  # the toolkit's figure: how far an implementation may be from the oracle, in travel
ROUNDING = 2e-6  # what 32-bit arithmetic may add to that, of the value's size where that is above 1
PLACES = 32  # a stretch is asked at its two ends and at 31 places between them
KOTLIN_ROWS = 300  # rows built by one Kotlin function: a JVM method holds 65 535 bytes of code

# ----------------------------------------------------------------------------------------------------------------------
# The cases
# ----------------------------------------------------------------------------------------------------------------------

LAW_NAMES = {oracle.LINEAR: "linear", oracle.LOGARITHMIC: "logarithmic", oracle.RATIO_CUBIC: "ratio cubic", oracle.FADER: "fader"}

# A scale for each law, the two values its eleven bent stretches run between, its straight stretches, and the six values
# of its shape (below). The fader's values are in dB, and its shape starts in silence.
SCALES = {
    oracle.LINEAR: oracle.Scale(oracle.LINEAR, -100.0, 100.0),  # a track's pan
    oracle.LOGARITHMIC: oracle.Scale(oracle.LOGARITHMIC, 20.0, 20000.0),  # a frequency in Hz
    oracle.RATIO_CUBIC: oracle.Scale(oracle.RATIO_CUBIC, 1.0, 20.0),  # a compressor's ratio
    oracle.FADER: oracle.VOLUME,  # a track's volume
}
BENT = {
    oracle.LINEAR: (-60.0, 80.0),
    oracle.LOGARITHMIC: (100.0, 8000.0),
    oracle.RATIO_CUBIC: (2.0, 12.0),
    oracle.FADER: (-48.0, 3.0),
}
STRAIGHT = {
    oracle.LINEAR: ((-100.0, 100.0), (75.0, -25.0)),
    oracle.LOGARITHMIC: ((20.0, 20000.0), (5000.0, 50.0)),
    oracle.RATIO_CUBIC: ((1.0, 20.0), (16.0, 1.5)),
    oracle.FADER: ((-60.0, 6.0), (6.0, -60.0), (oracle.SILENCE, 0.0)),
}
SHAPE = {
    oracle.LINEAR: (-80.0, 40.0, 100.0, -30.0, 65.0),
    oracle.LOGARITHMIC: (60.0, 1200.0, 16000.0, 300.0, 20000.0),
    oracle.RATIO_CUBIC: (1.0, 4.0, 20.0, 2.5, 10.0),
    oracle.FADER: (oracle.SILENCE, -12.0, 0.0, -30.0, 6.0),
}
SPLIT_AT = [step / 10.0 for step in range(1, 10)]  # the nine fractions a bend is split at
MOULD_TO = [0.0, 0.15, 0.3, 0.5, 0.7, 0.85, 1.0]  # the seven heights the handle is dragged to


class EnginePoint(NamedTuple):
    """A point as the engine takes it (`tembra_automation_point`)."""

    beats: float
    value: float  # in the unit of the setter the curve replaces
    travel: float
    bend_x: float
    bend_y: float


class Probe(NamedTuple):
    beats: float
    value: float  # the curve's value here, in the control's own unit
    before: float  # the value just before this place
    travel: float  # the travel of `value`
    engine: float  # the value in the engine's unit
    engine_before: float
    within: float  # how far the engine's value may be from `engine`: TRAVEL of travel, in the engine's unit
    rest: bool  # true where the value is a point's stored number


class Curve(NamedTuple):
    name: str
    kind: str  # "bend", "straight" or "shape"
    scale: oracle.Scale
    points: list
    engine_points: list
    probes: list


class Split(NamedTuple):
    bend: tuple
    at: float
    height: float
    left: tuple
    right: tuple


class Mould(NamedTuple):
    bend: tuple
    height: float
    moulded: tuple
    handle: float


class Heights(NamedTuple):
    bend: tuple
    at: tuple


def moving_travel(curve: Curve, beats: float) -> Optional[float]:
    """The travel the curve passes at a place inside a stretch that moves, or None where the value rests on a point's
    stored number."""
    index, height = oracle.place_in(curve.points, beats)
    if height is None:
        return None
    start = oracle.travel_of(curve.scale, curve.points[index].value)
    end = oracle.travel_of(curve.scale, curve.points[index + 1].value)
    return start + (end - start) * height


def engine_at(points: list, beats: float, scale: oracle.Scale, before: bool) -> float:
    index, height = oracle.place_in(points, beats, before)
    if height is None:
        return oracle.engine_value(scale, points[index].value)
    start, end = oracle.travel_of(scale, points[index].value), oracle.travel_of(scale, points[index + 1].value)
    return oracle.engine_value_of(scale, start + (end - start) * height)


def probe(curve_points: list, beats: float, scale: oracle.Scale) -> Probe:
    value = oracle.value_at(curve_points, beats, scale)
    engine = engine_at(curve_points, beats, scale, False)
    index, height = oracle.place_in(curve_points, beats)
    within = ROUNDING * max(1.0, abs(engine))
    if height is not None:
        start = oracle.travel_of(scale, curve_points[index].value)
        end = oracle.travel_of(scale, curve_points[index + 1].value)
        travel = start + (end - start) * height
        within += max(abs(oracle.engine_value_of(scale, travel + step) - engine) for step in (-TRAVEL, TRAVEL))
    return Probe(
        beats=beats,
        value=value,
        before=oracle.value_before(curve_points, beats, scale),
        travel=oracle.travel_of(scale, value),
        engine=engine,
        engine_before=engine_at(curve_points, beats, scale, True),
        within=within,
        rest=height is None,
    )


def curve(name: str, kind: str, scale: oracle.Scale, points: list, extra: tuple = ()) -> Curve:
    """A case: its points, the same as the engine takes them, and its probes: `extra` places and, for every stretch that
    has a length, its two ends and 31 places between them (a shared end once)."""
    places = set(extra)
    for here, following in zip(points, points[1:]):
        if following.beats > here.beats:
            for step in range(PLACES + 1):
                places.add(here.beats + (following.beats - here.beats) * step / PLACES)
    engine_points = [
        EnginePoint(point.beats, oracle.engine_value(scale, point.value), oracle.travel_of(scale, point.value), *(point.bend or oracle.STRAIGHT))
        for point in points
    ]
    return Curve(name, kind, scale, points, engine_points, [probe(points, place, scale) for place in sorted(places)])


def bend_name(bend: tuple) -> str:
    return "straight" if bend == oracle.STRAIGHT else "bend %g, %g" % bend


def value_name(value: float) -> str:
    return "silence" if value == oracle.SILENCE else "%g" % value


def curves() -> list:
    cases = []
    for law, scale in SCALES.items():
        said = LAW_NAMES[law]
        first, second = BENT[law]
        for bend in oracle.FIXTURE_BENDS:
            stored = None if bend == oracle.STRAIGHT else bend
            cases.append(
                curve(f"{said}, {bend_name(bend)}", "bend", scale, [oracle.Point(2.0, first, stored), oracle.Point(5.0, second)])
            )
        for start, end in STRAIGHT[law]:
            cases.append(
                curve(
                    f"{said}, straight from {value_name(start)} to {value_name(end)}",
                    "straight",
                    scale,
                    [oracle.Point(4.0, start), oracle.Point(12.0, end)],
                )
            )
        # A rise, a bent rise, a sudden change, a stretch between equal values and a bent end.
        a, b, c, d, e = SHAPE[law]
        cases.append(
            curve(
                f"{said}, a shape",
                "shape",
                scale,
                [
                    oracle.Point(1.0, a),
                    oracle.Point(2.0, b, (0.25, 1.0)),
                    oracle.Point(3.5, c),
                    oracle.Point(3.5, d, (1.0, 0.0)),  # the bend of a stretch between equal values means nothing
                    oracle.Point(4.5, d, (0.0, 1.0)),
                    oracle.Point(6.0, e),
                ],
                extra=(0.0, 0.5, 6.5, 100.0),
            )
        )
    return cases


def splits() -> list:
    rows = []
    for bend in oracle.FIXTURE_BENDS:
        for at in SPLIT_AT:
            left, right = oracle.split(bend, at)
            rows.append(Split(bend, at, oracle.bend_at(bend, at), left, right))
    return rows


def moulds() -> list:
    rows = []
    for bend in oracle.FIXTURE_BENDS:
        for height in MOULD_TO:
            moulded = oracle.moulded(bend, height)
            rows.append(Mould(bend, height, moulded, oracle.handle(moulded)))
    return rows


def heights() -> list:
    return [Heights(bend, tuple(oracle.bend_at(bend, step / PLACES) for step in range(PLACES + 1))) for bend in oracle.FIXTURE_BENDS]


def verify(cases: list) -> None:
    """Refuses a list of cases that the tests could not hold an implementation to."""
    names = [case.name for case in cases]
    if len(set(names)) != len(names):
        raise ValueError("two cases share a name")
    for case in cases:
        for asked in case.probes:
            travel = moving_travel(case, asked.beats)
            # Where the fader falls silent a ten-thousandth of travel decides between −60 dB and nothing.
            if case.scale.law == oracle.FADER and travel is not None and abs(travel - oracle.FADER_SILENT_BELOW) <= 5e-4:
                raise ValueError(f"{case.name}: the place {asked.beats} stands on the edge of silence")


# ----------------------------------------------------------------------------------------------------------------------
# Numbers as text
# ----------------------------------------------------------------------------------------------------------------------


def double_text(value: float) -> str:
    """A result: twelve significant digits, always with a decimal point, valid in both languages. A number smaller than
    1e-12 is rounding noise and is written as 0.0."""
    if not math.isfinite(value):
        raise ValueError(f"{value} is not a number a fixture can hold as a double")
    if abs(value) < 1e-12:
        return "0.0"
    mantissa, _, exponent = ("%.12g" % value).partition("e")
    if "." not in mantissa:
        mantissa += ".0"
    return mantissa + (f"e{int(exponent)}" if exponent else "")


def single(value: float) -> float:
    """The 32-bit float nearest to [value]: what a point stores and the ABI carries."""
    return struct.unpack("<f", struct.pack("<f", value))[0]


def float_text(value: float, silence: str) -> str:
    """A stored value: the shortest decimal that reads back as the same 32-bit float, with the `f` both languages take;
    silence as the language writes it."""
    if value == oracle.SILENCE:
        return silence
    target = single(value)
    text = repr(target)
    for digits in range(1, 10):
        text = "%.*g" % (digits, target)
        if single(float(text)) == target:
            break
    if "e" in text:
        text = ("%.12f" % float(text)).rstrip("0")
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


def packed(items: list, indent: int) -> list:
    """Comma-separated items as lines no wider than WIDTH, each item followed by a comma. An item that is wider than a
    line by itself is broken after one of its own commas and goes on four columns further in."""
    lines, line = [], ""
    for item in items:
        piece = item + ","
        if line and len(line) + 1 + len(piece) > WIDTH:
            lines.append(line)
            line = ""
        if not line and indent + len(piece) > WIDTH:
            cut = piece.rfind(", ", 0, WIDTH - indent) + 1
            if cut <= 0:
                raise ValueError(f"{item!r} cannot be broken to fit a line")
            lines.append(" " * indent + piece[:cut])
            lines.append(" " * (indent + 4) + piece[cut + 1 :])
            continue
        line = " " * indent + piece if not line else line + " " + piece
    if line:
        lines.append(line)
    return lines


def checked(lines: list) -> list:
    """The lines, once none is wider than WIDTH or ends in a blank."""
    for line in lines:
        if len(line) > WIDTH or line != line.rstrip():
            raise ValueError(f"a line the files cannot hold: {line!r}")
    return lines


# ----------------------------------------------------------------------------------------------------------------------
# What both files say about themselves
# ----------------------------------------------------------------------------------------------------------------------

MARK = "GENERATED by tools/make-automation-fixtures.py from tools/automation_oracle.py: do not edit (run the tool from app/)."

ABOUT = """\
Automation's expected numbers (feature 015): what tools/automation_oracle.py, the readable statement of
specs/015-automation/contracts/automation-sound-and-timing.md §1 to §3, gives for a fixed list of curves and bends.

To change a number, change the contract and the oracle, then run `python3 tools/make-automation-fixtures.py` from app/
and commit both files; `python3 -m unittest discover -s tools/tests` (and CI with it) fails while either is stale. The
twin of this file is `{twin}`, the same tables for {reader}.

How to read it:
- Every expected number is computed in double precision and written with twelve significant digits. A stored value, a
  travel of a point and a bend are written as the 32-bit floats a point holds.
- A law is 0 linear, 1 logarithmic, 2 ratio cubic, 3 fader (the ABI's `TEMBRA_LAW_*`). `low` and `high` are the range
  the travel spans; the fader does not read them and they are written as 0.
- A point's `value` is in the control's own unit, as the document stores it (a volume in dB, silence as negative
  infinity). Its `engine` is the same in the unit of the setter the curve replaces, which differs for the fader alone:
  a linear gain, 0 for silence. `travel` is the control's travel at the value, and the bend is that of the stretch that
  follows the point (0.5, 0.5 is straight).
- A probe asks a curve at a place in beats. `value` and `before` are `valueAt` and `valueBefore` in the control's unit;
  `travel` is the travel of `value`. `engine` and `engineBefore` are the same in the engine's unit, and `within` is how
  far an implementation's answer may lie from them there: a ten-thousandth of the travel, taken through the law at this
  place, and what 32-bit arithmetic adds. `rest` is true where the value is a point's stored number (at a point, before
  the first, at or after the last, between equal values): there an implementation answers that number bit for bit.
- Compare a value in the control's unit through its travel: the travel of the answer within 0.0001 of `travel`.

Tables:
- `{curves}` ({curve_count}): for each of the four laws eleven bent stretches (the corners of the bend's square, its
  edges' middles, the handle's two ends on a stretch that was split, and straight), straight stretches both ways, and a
  shape with a sudden change, a stretch between equal values and places before its first and after its last point. A
  stretch is asked at 33 places.
- `{heights}` ({bend_count}): each of the eleven bends at 33 fractions of the stretch's length, `at(k / 32)`.
- `{splits}` ({split_count}): each bend split at nine fractions: the height there and the two parts' bends.
- `{moulds}` ({mould_count}): each bend with its handle dragged to seven heights: the bend it becomes, and where the
  handle then stands (at the height, or as near as the bend's square lets it).
"""


def about(twin: str, reader: str, names: dict, numbers: dict, prefix: str) -> list:
    """The text above as lines behind [prefix], each paragraph and each item of a list wrapped to WIDTH."""
    lines = []
    for block in ABOUT.format(twin=twin, reader=reader, **names, **numbers).split("\n\n"):
        items = re.split(r"\n(?=- )", block.strip("\n"))
        for item in items:
            words = " ".join(item.split())
            hanging = "  " if words.startswith("- ") else ""
            lines += textwrap.wrap(
                words,
                WIDTH,
                initial_indent=prefix,
                subsequent_indent=prefix + hanging,
                break_long_words=False,
                break_on_hyphens=False,
            )
        lines.append(prefix.rstrip())
    return lines[:-1]


def counts(cases: list) -> dict:
    return {
        "curve_count": len(cases),
        "bend_count": len(oracle.FIXTURE_BENDS),
        "split_count": len(splits()),
        "mould_count": len(moulds()),
    }


# ----------------------------------------------------------------------------------------------------------------------
# Kotlin
# ----------------------------------------------------------------------------------------------------------------------

KOTLIN_SILENCE = "Float.NEGATIVE_INFINITY"


def kotlin_point(point: oracle.Point, engine: EnginePoint) -> str:
    return "PointRow(%s)" % ", ".join(
        [
            double_text(point.beats),
            float_text(point.value, KOTLIN_SILENCE),
            float_text(engine.value, KOTLIN_SILENCE),
            float_text(engine.travel, KOTLIN_SILENCE),
            float_text(engine.bend_x, KOTLIN_SILENCE),
            float_text(engine.bend_y, KOTLIN_SILENCE),
        ]
    )


def probe_fields(asked: Probe, silence: str, true: str, false: str) -> str:
    return ", ".join(
        [
            double_text(asked.beats),
            float_text(asked.value, silence),
            float_text(asked.before, silence),
            double_text(asked.travel),
            double_text(asked.engine),
            double_text(asked.engine_before),
            double_text(asked.within),
            true if asked.rest else false,
        ]
    )


def bend_fields(bend: tuple) -> list:
    return [float_text(bend[0], ""), float_text(bend[1], "")]


def kotlin_chunks(name: str, row_type: str, rows: list) -> list:
    """`val name: Array<row_type>`, built by as many functions as its rows need."""
    lines = []
    parts = [rows[start : start + KOTLIN_ROWS] for start in range(0, len(rows), KOTLIN_ROWS)]
    calls = " + ".join(f"{name}{index}()" for index in range(len(parts)))
    lines.append(f"    val {name}: Array<{row_type}> = {calls}")
    for index, part in enumerate(parts):
        lines.append("")
        lines.append(f"    private fun {name}{index}(): Array<{row_type}> = arrayOf(")
        lines += packed(part, 8)
        lines.append("    )")
    return lines


def kotlin_text(cases: list) -> str:
    names = {"curves": "curves", "heights": "heights", "splits": "splits", "moulds": "moulds"}
    lines = ["// " + MARK, "package audio.tembra.core.automation", "", "/**"]
    lines += about("engine/tests/fixtures/automation_fixtures.h", "the engine's tests", names, counts(cases), " * ")
    lines += [" */", "internal object AutomationFixtures {"]
    lines += [
        "    /** A point: its place, its value as the document stores it and as the engine takes it, its travel, its bend. */",
        "    class PointRow(",
        "        val beats: Double,",
        "        val value: Float,",
        "        val engine: Float,",
        "        val travel: Float,",
        "        val bendX: Float,",
        "        val bendY: Float,",
        "    )",
        "",
        "    /** A curve asked at a place. */",
        "    class ProbeRow(",
        "        val beats: Double,",
        "        val value: Float,",
        "        val before: Float,",
        "        val travel: Double,",
        "        val engine: Double,",
        "        val engineBefore: Double,",
        "        val within: Double,",
        "        val rest: Boolean,",
        "    )",
        "",
        "    /** A curve: what it is, its kind (`bend`, `straight` or `shape`), its scale, its points and its probes. */",
        "    class CurveCase(",
        "        val name: String,",
        "        val kind: String,",
        "        val law: Int,",
        "        val low: Float,",
        "        val high: Float,",
        "        val points: Array<PointRow>,",
        "        val probes: Array<ProbeRow>,",
        "    )",
        "",
        "    /** A bend at the 33 fractions `k / 32` of its stretch's length. */",
        "    class HeightsRow(val x: Float, val y: Float, val at: DoubleArray)",
        "",
        "    /** A bend split at the fraction [at]: the height there and the two parts' bends. */",
        "    class SplitRow(",
        "        val x: Float,",
        "        val y: Float,",
        "        val at: Float,",
        "        val height: Double,",
        "        val leftX: Double,",
        "        val leftY: Double,",
        "        val rightX: Double,",
        "        val rightY: Double,",
        "    )",
        "",
        "    /** A bend with its handle dragged to [height]: the `y` it takes (`x` is kept) and where the handle stands. */",
        "    class MouldRow(val x: Float, val y: Float, val height: Float, val mouldedY: Double, val handle: Double)",
        "",
        "    val curves: Array<CurveCase> = arrayOf(",
    ]
    lines += packed([f"curve{index}()" for index in range(len(cases))], 8)
    lines.append("    )")
    for index, case in enumerate(cases):
        low, high = engine_range(case.scale)
        lines += [
            "",
            f"    private fun curve{index}(): CurveCase = CurveCase(",
            f"        {quoted(case.name)},",
            f"        {quoted(case.kind)},",
            f"        {case.scale.law},",
            f"        {float_text(low, '')},",
            f"        {float_text(high, '')},",
            "        arrayOf(",
        ]
        lines += packed([kotlin_point(point, engine) for point, engine in zip(case.points, case.engine_points)], 12)
        lines += ["        ),", "        arrayOf("]
        lines += packed(["ProbeRow(%s)" % probe_fields(asked, KOTLIN_SILENCE, "true", "false") for asked in case.probes], 12)
        lines += ["        ),", "    )"]
    lines.append("")
    lines.append("    val heights: Array<HeightsRow> = arrayOf(")
    for row in heights():
        lines += ["        HeightsRow(", "            %s," % ", ".join(bend_fields(row.bend)), "            doubleArrayOf("]
        lines += packed([double_text(value) for value in row.at], 16)
        lines += ["            ),", "        ),"]
    lines.append("    )")
    lines.append("")
    lines += kotlin_chunks(
        "splits",
        "SplitRow",
        [
            "SplitRow(%s)"
            % ", ".join(
                bend_fields(row.bend)
                + [float_text(row.at, ""), double_text(row.height)]
                + [double_text(v) for v in (*row.left, *row.right)]
            )
            for row in splits()
        ],
    )
    lines.append("")
    lines += kotlin_chunks(
        "moulds",
        "MouldRow",
        [
            "MouldRow(%s)"
            % ", ".join(bend_fields(row.bend) + [float_text(row.height, ""), double_text(row.moulded[1]), double_text(row.handle)])
            for row in moulds()
        ],
    )
    lines.append("}")
    return "\n".join(checked(lines)) + "\n"


def engine_range(scale: oracle.Scale) -> tuple:
    return (0.0, 0.0) if scale.law == oracle.FADER else (scale.low, scale.high)


# ----------------------------------------------------------------------------------------------------------------------
# C++
# ----------------------------------------------------------------------------------------------------------------------

CPP_SILENCE = "kAutomationSilence"


def cpp_text(cases: list) -> str:
    names = {"curves": "kAutomationCurves", "heights": "kBendHeights", "splits": "kBendSplits", "moulds": "kBendMoulds"}
    twin = "shared/core/src/commonTest/kotlin/audio/tembra/core/automation/AutomationFixtures.kt"
    lines = ["// " + MARK, "//"]
    lines += about(twin, "the core's tests (each table there has this one's name without its prefix)", names, counts(cases), "// ")
    lines += [
        "#ifndef TEMBRA_TESTS_FIXTURES_AUTOMATION_FIXTURES_H",
        "#define TEMBRA_TESTS_FIXTURES_AUTOMATION_FIXTURES_H",
        "",
        "#include <array>",
        "#include <cstddef>",
        "#include <limits>",
        "#include <string_view>",
        "",
        "namespace tembra::fixtures {",
        "",
        "/** A silent fader as the document stores it. */",
        f"inline constexpr float {CPP_SILENCE} = -std::numeric_limits<float>::infinity();",
        "",
        "/** A point: its place, its value as the document stores it and as the engine takes it, its travel, its bend. */",
        "struct AutomationPointRow {",
        "    double beats;",
        "    float value;",
        "    float engine;",
        "    float travel;",
        "    float bendX;",
        "    float bendY;",
        "};",
        "",
        "/** A curve asked at a place. */",
        "struct AutomationProbeRow {",
        "    double beats;",
        "    float value;",
        "    float before;",
        "    double travel;",
        "    double engine;",
        "    double engineBefore;",
        "    double within;",
        "    bool rest;",
        "};",
        "",
        "/** A curve: what it is, its kind (`bend`, `straight` or `shape`), its scale, its points and its probes. */",
        "struct AutomationCurveCase {",
        "    std::string_view name;",
        "    std::string_view kind;",
        "    unsigned law;",
        "    float low;",
        "    float high;",
        "    const AutomationPointRow* points;",
        "    std::size_t pointCount;",
        "    const AutomationProbeRow* probes;",
        "    std::size_t probeCount;",
        "};",
        "",
        "/** A bend at the 33 fractions `k / 32` of its stretch's length. */",
        "struct BendHeightsRow {",
        "    float x;",
        "    float y;",
        "    std::array<double, 33> at;",
        "};",
        "",
        "/** A bend split at the fraction `at`: the height there and the two parts' bends. */",
        "struct BendSplitRow {",
        "    float x;",
        "    float y;",
        "    float at;",
        "    double height;",
        "    double leftX;",
        "    double leftY;",
        "    double rightX;",
        "    double rightY;",
        "};",
        "",
        "/** A bend with its handle dragged to `height`: the `y` it takes (`x` is kept) and where the handle stands. */",
        "struct BendMouldRow {",
        "    float x;",
        "    float y;",
        "    float height;",
        "    double mouldedY;",
        "    double handle;",
        "};",
        "",
        "namespace automation_rows {",
    ]
    for index, case in enumerate(cases):
        lines += ["", f"// {case.name}", f"inline constexpr std::array<AutomationPointRow, {len(case.points)}> kPoints{index}{{{{"]
        lines += packed(
            [
                "{%s}"
                % ", ".join(
                    [
                        double_text(point.beats),
                        float_text(point.value, CPP_SILENCE),
                        float_text(engine.value, CPP_SILENCE),
                        float_text(engine.travel, CPP_SILENCE),
                        float_text(engine.bend_x, CPP_SILENCE),
                        float_text(engine.bend_y, CPP_SILENCE),
                    ]
                )
                for point, engine in zip(case.points, case.engine_points)
            ],
            4,
        )
        lines += ["}};", f"inline constexpr std::array<AutomationProbeRow, {len(case.probes)}> kProbes{index}{{{{"]
        lines += packed(["{%s}" % probe_fields(asked, CPP_SILENCE, "true", "false") for asked in case.probes], 4)
        lines.append("}};")
    lines += ["", "}  // namespace automation_rows", "", f"inline constexpr std::array<AutomationCurveCase, {len(cases)}> kAutomationCurves{{{{"]
    for index, case in enumerate(cases):
        low, high = engine_range(case.scale)
        lines.append(
            f"    {{{quoted(case.name)}, {quoted(case.kind)}, {case.scale.law}u, {float_text(low, '')}, {float_text(high, '')},"
        )
        lines.append(f"     automation_rows::kPoints{index}.data(), automation_rows::kPoints{index}.size(),")
        lines.append(f"     automation_rows::kProbes{index}.data(), automation_rows::kProbes{index}.size()}},")
    lines += ["}};", "", f"inline constexpr std::array<BendHeightsRow, {len(heights())}> kBendHeights{{{{"]
    for row in heights():
        lines.append("    {%s, {{" % ", ".join(bend_fields(row.bend)))
        lines += packed([double_text(value) for value in row.at], 8)
        lines.append("    }}},")
    lines += ["}};", "", f"inline constexpr std::array<BendSplitRow, {len(splits())}> kBendSplits{{{{"]
    lines += packed(
        [
            "{%s}"
            % ", ".join(
                bend_fields(row.bend) + [float_text(row.at, ""), double_text(row.height)] + [double_text(v) for v in (*row.left, *row.right)]
            )
            for row in splits()
        ],
        4,
    )
    lines += ["}};", "", f"inline constexpr std::array<BendMouldRow, {len(moulds())}> kBendMoulds{{{{"]
    lines += packed(
        [
            "{%s}" % ", ".join(bend_fields(row.bend) + [float_text(row.height, ""), double_text(row.moulded[1]), double_text(row.handle)])
            for row in moulds()
        ],
        4,
    )
    lines += ["}};", "", "}  // namespace tembra::fixtures", "", "#endif  // TEMBRA_TESTS_FIXTURES_AUTOMATION_FIXTURES_H"]
    return "\n".join(checked(lines)) + "\n"


# ----------------------------------------------------------------------------------------------------------------------
# The files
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
    cases = curves()
    verify(cases)
    return {CPP_PATH: cpp_text(cases), KOTLIN_PATH: kotlin_text(cases)}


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
            print(f"stale: {path} (run `python3 tools/make-automation-fixtures.py` from app/ and commit the result)")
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
