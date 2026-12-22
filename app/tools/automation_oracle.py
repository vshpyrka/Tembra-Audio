"""The oracle of automation (feature 015, research R3, R4; specs/015-automation/contracts/automation-sound-and-timing.md
§1 to §3): what a curve's value is at a place, the four laws that turn a control's travel into a value, and the bend of
a stretch with its split and its handle.

The same definition exists in Kotlin (`core.curve.Bend`, `core.automation.AutomationCurve.valueAt`, the scales) and in
C++ (`engine/src/automation/curve_eval.h`, `travel_laws.h`). This file is written from the contract alone, in double
precision and as plainly as the contract states it, and `tools/make-automation-fixtures.py` writes the numbers the other
two are held to. After a change here run that tool from app/ and commit both files it writes.

Standard library only.
"""
from __future__ import annotations

import math
from typing import NamedTuple, Optional

# ----------------------------------------------------------------------------------------------------------------------
# §2. The laws of travel
# ----------------------------------------------------------------------------------------------------------------------

LINEAR = 0
LOGARITHMIC = 1
RATIO_CUBIC = 2
FADER = 3

SILENCE = -math.inf

# The fader's taper (feature 012): the knots from the top of the throw down, each a travel and its gain in dB. Between
# two knots the gain is a straight line in dB; below the last one the fader is silent.
FADER_KNOTS = ((1.0, 6.0), (0.7, 0.0), (0.5, -12.0), (0.2, -40.0), (0.02, -60.0))
FADER_SILENT_BELOW = FADER_KNOTS[-1][0]


class Scale(NamedTuple):
    """A setting's scale: its law and the range the travel 0…1 spans, in the value's unit. FADER does not read the
    range: its ends are the taper's, silence and +6 dB."""

    law: int
    low: float
    high: float


VOLUME = Scale(FADER, SILENCE, FADER_KNOTS[0][1])


def _held(travel: float) -> float:
    return min(1.0, max(0.0, travel))


def _fader_db(travel: float) -> float:
    if travel < FADER_SILENT_BELOW:
        return SILENCE
    if travel >= FADER_KNOTS[0][0]:
        return FADER_KNOTS[0][1]
    for (upper_travel, upper_db), (lower_travel, lower_db) in zip(FADER_KNOTS, FADER_KNOTS[1:]):
        if travel >= lower_travel:
            if travel == lower_travel:
                return lower_db
            return lower_db + (travel - lower_travel) / (upper_travel - lower_travel) * (upper_db - lower_db)
    return FADER_KNOTS[-1][1]


def _fader_travel(db: float) -> float:
    if db == SILENCE:
        return 0.0
    if db >= FADER_KNOTS[0][1]:
        return FADER_KNOTS[0][0]
    for (upper_travel, upper_db), (lower_travel, lower_db) in zip(FADER_KNOTS, FADER_KNOTS[1:]):
        if db >= lower_db:
            if db == lower_db:
                return lower_travel
            return lower_travel + (db - lower_db) / (upper_db - lower_db) * (upper_travel - lower_travel)
    return FADER_KNOTS[-1][0]  # under −60 dB and not silence: the bottom knot


def _checked(scale: Scale) -> None:
    if scale.law == LOGARITHMIC and not (0.0 < scale.low < scale.high):
        raise ValueError(f"a logarithmic range starts above zero and rises: {scale.low}…{scale.high}")
    if scale.law in (LINEAR, RATIO_CUBIC) and not (scale.low < scale.high):
        raise ValueError(f"a range rises: {scale.low}…{scale.high}")
    if scale.law not in (LINEAR, LOGARITHMIC, RATIO_CUBIC, FADER):
        raise ValueError(f"no law {scale.law}")


def value_of(scale: Scale, travel: float) -> float:
    """`valueAt(u)`: the value at a travel, which is held inside 0…1."""
    _checked(scale)
    u = _held(travel)
    if scale.law == LINEAR:
        return scale.low + u * (scale.high - scale.low)
    if scale.law == LOGARITHMIC:
        return scale.low * (scale.high / scale.low) ** u
    if scale.law == RATIO_CUBIC:
        return scale.low + u * u * u * (scale.high - scale.low)
    return _fader_db(u)


def travel_of(scale: Scale, value: float) -> float:
    """`travelOf(v)`: the travel 0…1 of a value; a value outside the range reads as the nearer end."""
    _checked(scale)
    if scale.law == FADER:
        return _fader_travel(value)
    held = min(scale.high, max(scale.low, value))
    if scale.law == LINEAR:
        return (held - scale.low) / (scale.high - scale.low)
    if scale.law == LOGARITHMIC:
        return math.log(held / scale.low) / math.log(scale.high / scale.low)
    return ((held - scale.low) / (scale.high - scale.low)) ** (1.0 / 3.0)


def gain_of_db(db: float) -> float:
    """A level in dB as the linear gain the engine's setter takes: 0 for silence."""
    return 0.0 if db == SILENCE else 10.0 ** (db / 20.0)


def fader_gain(travel: float) -> float:
    """The engine's FADER law: the taper's dB as a linear gain, and 0 below the last knot."""
    return gain_of_db(_fader_db(_held(travel)))


def engine_value_of(scale: Scale, travel: float) -> float:
    """What the engine's law answers at a travel: a linear gain for FADER, the value itself for the others."""
    return fader_gain(travel) if scale.law == FADER else value_of(scale, travel)


def engine_value(scale: Scale, value: float) -> float:
    """A stored value in the unit of the setter the curve replaces: a linear gain for FADER, itself for the others."""
    return gain_of_db(value) if scale.law == FADER else value


# ----------------------------------------------------------------------------------------------------------------------
# §1 and §3. The bend of a stretch
# ----------------------------------------------------------------------------------------------------------------------

STRAIGHT = (0.5, 0.5)

# The eleven bends the fixtures hold: the corners, the edges' middles, the handle's two ends on a stretch that was split
# (its x off the middle, its y at the box), and straight.
FIXTURE_BENDS = (
    (0.0, 0.0),
    (0.0, 1.0),
    (1.0, 0.0),
    (1.0, 1.0),
    (0.5, 0.0),
    (0.5, 1.0),
    (0.0, 0.5),
    (1.0, 0.5),
    (0.25, 1.0),
    (0.75, 0.0),
    STRAIGHT,
)


def _bend(bend) -> tuple:
    x, y = bend
    if not (0.0 <= x <= 1.0 and 0.0 <= y <= 1.0):  # also false for a number that is not one
        raise ValueError(f"a bend lies in 0…1: {bend}")
    return x, y


def _t(x: float, p: float) -> float:
    """The segment's own parameter at the fraction `p` of the stretch's length."""
    if p <= 0.0:
        return 0.0
    if p >= 1.0:
        return 1.0
    return p / (x + math.sqrt(x * x + (1.0 - 2.0 * x) * p))


def _s(y: float, t: float) -> float:
    return 2.0 * (1.0 - t) * t * y + t * t


def bend_at(bend, p: float) -> float:
    """The fraction of the stretch's height at the fraction `p` of its length."""
    x, y = _bend(bend)
    return _s(y, _t(x, p))


def split(bend, p: float) -> tuple:
    """The bends of the two parts of a stretch cut at the fraction `p`; a part without length or height is straight."""
    x, y = _bend(bend)
    t = _t(x, p)
    s = _s(y, t)
    left = STRAIGHT if p <= 0.0 or s <= 0.0 else (_unit(t * x / p), _unit(t * y / s))
    right = (
        STRAIGHT
        if p >= 1.0 or s >= 1.0
        else (_unit(((1.0 - t) * x + t - p) / (1.0 - p)), _unit(((1.0 - t) * y + t - s) / (1.0 - s)))
    )
    return left, right


def _unit(value: float) -> float:
    """A coordinate that the arithmetic left a last bit outside 0…1, held to it."""
    return min(1.0, max(0.0, value))


def handle(bend) -> float:
    """Where the bend handle stands: the height at the middle of the stretch's length."""
    return bend_at(bend, 0.5)


def moulded(bend, height: float) -> tuple:
    """The bend whose handle lies at `height`: `x` is kept, `y` is held in 0…1."""
    x, _ = _bend(bend)
    t0 = _t(x, 0.5)
    return x, _unit((height - t0 * t0) / (2.0 * (1.0 - t0) * t0))


# ----------------------------------------------------------------------------------------------------------------------
# §1. The value of a curve at a place
# ----------------------------------------------------------------------------------------------------------------------


class Point(NamedTuple):
    """One point: its place in beats, its value in the control's own unit, and the bend of the stretch that follows it
    (none is straight)."""

    beats: float
    value: float
    bend: Optional[tuple] = None


def place_in(points, beats: float, before: bool = False) -> tuple:
    """Where a place lies in a curve: `(i, None)` where the value is point `i`'s stored number (before the first point,
    at a point, at or after the last, on a stretch between equal values), and `(i, s)` inside the stretch after point
    `i`, at the fraction `s` of its height. With `before` the place is taken from just before it, which differs at a
    sudden change alone: there the earlier of the two points answers."""
    if not points:
        raise ValueError("a curve has at least one point")
    if beats < points[0].beats:
        return 0, None
    # Of two points at one place the later one is `i`: the sudden change belongs to its place.
    i = max(index for index, point in enumerate(points) if point.beats <= beats)
    if beats == points[i].beats:
        if before and i > 0 and points[i - 1].beats == beats:
            return i - 1, None
        return i, None
    if i == len(points) - 1:
        return i, None
    here, following = points[i], points[i + 1]
    if here.value == following.value:
        return i, None
    p = (beats - here.beats) / (following.beats - here.beats)
    return i, bend_at(here.bend or STRAIGHT, p)


def _evaluate(points, beats: float, scale: Scale, before: bool) -> float:
    i, height = place_in(points, beats, before)
    if height is None:
        return points[i].value
    start, end = travel_of(scale, points[i].value), travel_of(scale, points[i + 1].value)
    return value_of(scale, start + (end - start) * height)


def value_at(points, beats: float, scale: Scale) -> float:
    """The value of the curve with these points at a place."""
    return _evaluate(points, beats, scale, before=False)


def value_before(points, beats: float, scale: Scale) -> float:
    """The value just before a place: `value_at`, except at a sudden change, where it is the earlier point's value."""
    return _evaluate(points, beats, scale, before=True)
