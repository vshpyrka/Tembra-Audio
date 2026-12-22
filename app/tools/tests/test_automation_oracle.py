"""Tests of tools/automation_oracle.py (feature 015, T008): the oracle against the claims of
specs/015-automation/contracts/automation-sound-and-timing.md §1 to §3. Run with
`python3 -m unittest discover -s app/tools/tests` from the repository root (or `-s tools/tests` from app/)."""
from __future__ import annotations

import math
import random
import sys
import unittest
from pathlib import Path

TOOLS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(TOOLS))

import automation_oracle as oracle  # noqa: E402  (the path above comes first)

Point = oracle.Point
PAN = oracle.Scale(oracle.LINEAR, -100.0, 100.0)
FREQUENCY = oracle.Scale(oracle.LOGARITHMIC, 20.0, 20000.0)
RATIO = oracle.Scale(oracle.RATIO_CUBIC, 1.0, 20.0)
VOLUME = oracle.VOLUME
SCALES = (PAN, FREQUENCY, RATIO, VOLUME)
TRAVEL = 1e-4  # the toolkit's figure: how far two evaluations may lie apart, in travel

# The eleven bends the fixtures hold: the corners, the edges' middles, the handle's two ends, straight.
BENDS = oracle.FIXTURE_BENDS
NINE = [i / 10.0 for i in range(1, 10)]
PLACES = [i / 32.0 for i in range(33)]


class ValueAtAPlaceTest(unittest.TestCase):
    def setUp(self):
        self.points = [Point(4.0, -50.0), Point(8.0, 50.0, (0.25, 1.0)), Point(8.0, -20.0), Point(12.0, 80.0)]

    def test_before_the_first_point_the_value_is_the_first_and_at_or_after_the_last_the_last(self):
        for place in (0.0, 1.5, 3.999):
            self.assertEqual(-50.0, oracle.value_at(self.points, place, PAN))
            self.assertEqual(-50.0, oracle.value_before(self.points, place, PAN))
        for place in (12.0, 12.001, 4000.0):
            self.assertEqual(80.0, oracle.value_at(self.points, place, PAN))
        self.assertEqual(80.0, oracle.value_before(self.points, 12.5, PAN))

    def test_at_a_point_the_value_is_the_points(self):
        self.assertEqual(-50.0, oracle.value_at(self.points, 4.0, PAN))
        self.assertEqual(80.0, oracle.value_at(self.points, 12.0, PAN))

    def test_of_two_points_at_one_place_the_later_one_counts(self):
        self.assertEqual(-20.0, oracle.value_at(self.points, 8.0, PAN))

    def test_value_before_differs_only_at_a_sudden_change(self):
        self.assertEqual(50.0, oracle.value_before(self.points, 8.0, PAN))
        for place in (0.0, 4.0, 5.0, 7.9, 8.1, 10.0, 12.0, 13.0):
            self.assertEqual(oracle.value_at(self.points, place, PAN), oracle.value_before(self.points, place, PAN), place)

    def test_a_straight_stretch_is_even_in_travel(self):
        self.assertAlmostEqual(-25.0, oracle.value_at(self.points, 5.0, PAN), places=9)
        self.assertAlmostEqual(0.0, oracle.value_at(self.points, 6.0, PAN), places=9)
        sweep = [Point(0.0, 20.0), Point(3.0, 20000.0)]
        self.assertAlmostEqual(200.0, oracle.value_at(sweep, 1.0, FREQUENCY), places=6)  # a decade a beat
        self.assertAlmostEqual(2000.0, oracle.value_at(sweep, 2.0, FREQUENCY), places=5)
        fade = [Point(0.0, 0.0), Point(4.0, -12.0)]  # travel 0.7 to 0.5: even in the fader's throw
        self.assertAlmostEqual(-6.0, oracle.value_at(fade, 2.0, VOLUME), places=9)

    def test_a_bent_stretch_follows_the_segment(self):
        stretch = [Point(0.0, 0.0, (0.5, 0.0)), Point(1.0, 100.0)]  # s = p²
        for place in PLACES:
            self.assertAlmostEqual(100.0 * place * place, oracle.value_at(stretch, place, PAN), places=9)
        stretch = [Point(0.0, 0.0, (0.5, 1.0)), Point(1.0, 100.0)]  # s = 2p − p²
        for place in PLACES:
            self.assertAlmostEqual(100.0 * (2.0 * place - place * place), oracle.value_at(stretch, place, PAN), places=9)

    def test_a_stretch_between_equal_values_is_that_value_whatever_the_bend(self):
        for bend in BENDS:
            flat = [Point(0.0, 3.3, bend), Point(4.0, 3.3)]
            for place in PLACES:
                self.assertEqual(3.3, oracle.value_at(flat, 4.0 * place, RATIO))  # the stored number, bit for bit

    def test_a_value_at_rest_is_the_stored_number(self):
        # 0.1 does not survive a trip through the travel and back in every law; the stored number must.
        for scale, value in ((PAN, 0.1), (FREQUENCY, 440.1), (RATIO, 4.1), (VOLUME, -6.1)):
            points = [Point(1.0, value), Point(2.0, value), Point(3.0, scale.high)]
            for place in (0.0, 1.0, 1.5, 2.0):
                self.assertEqual(value, oracle.value_at(points, place, scale))
            self.assertEqual(scale.high, oracle.value_at(points, 3.0, scale))

    def test_the_value_stays_between_its_two_points_and_never_turns_back(self):
        chance = random.Random(15)
        for _ in range(1000):
            bend = (chance.random(), chance.random())
            scale = chance.choice(SCALES)
            low = -60.0 if scale is VOLUME else scale.low
            first, second = (low + chance.random() * (scale.high - low) for _ in range(2))
            stretch = [Point(2.0, first, bend), Point(5.0, second)]
            values = [oracle.value_at(stretch, 2.0 + 3.0 * place, scale) for place in PLACES]
            bottom, top = min(first, second), max(first, second)
            slack = 1e-9 * max(1.0, abs(top), abs(bottom))
            for value in values:
                self.assertTrue(bottom - slack <= value <= top + slack, (bend, first, second, value))
            steps = [later - earlier for earlier, later in zip(values, values[1:])]
            rising = second >= first
            for step in steps:
                self.assertTrue(step >= -slack if rising else step <= slack, (bend, first, second, steps))

    def test_the_value_is_continuous_except_at_a_sudden_change(self):
        nearly = 8.0 - 1e-9
        self.assertAlmostEqual(50.0, oracle.value_at(self.points, nearly, PAN), places=5)
        self.assertAlmostEqual(-20.0, oracle.value_at(self.points, 8.0 + 1e-9, PAN), places=5)
        self.assertAlmostEqual(80.0, oracle.value_at(self.points, 12.0 - 1e-9, PAN), places=5)

    def test_a_curve_of_one_point_is_that_value_everywhere(self):
        for place in (0.0, 4.0, 9.0):
            self.assertEqual(-12.0, oracle.value_at([Point(4.0, -12.0)], place, VOLUME))
            self.assertEqual(-12.0, oracle.value_before([Point(4.0, -12.0)], place, VOLUME))


class LawsTest(unittest.TestCase):
    def test_linear(self):
        self.assertEqual(-100.0, oracle.value_of(PAN, 0.0))
        self.assertEqual(0.0, oracle.value_of(PAN, 0.5))
        self.assertEqual(100.0, oracle.value_of(PAN, 1.0))
        self.assertEqual(0.75, oracle.travel_of(PAN, 50.0))

    def test_logarithmic_gives_every_doubling_the_same_travel(self):
        self.assertAlmostEqual(20.0, oracle.value_of(FREQUENCY, 0.0), places=9)
        self.assertAlmostEqual(20000.0, oracle.value_of(FREQUENCY, 1.0), places=6)
        self.assertAlmostEqual(632.455532034, oracle.value_of(FREQUENCY, 0.5), places=6)
        octave = oracle.travel_of(FREQUENCY, 880.0) - oracle.travel_of(FREQUENCY, 440.0)
        self.assertAlmostEqual(octave, oracle.travel_of(FREQUENCY, 80.0) - oracle.travel_of(FREQUENCY, 40.0), places=12)
        self.assertAlmostEqual(math.log(2.0) / math.log(1000.0), octave, places=12)

    def test_ratio_cubic(self):
        self.assertEqual(1.0, oracle.value_of(RATIO, 0.0))
        self.assertAlmostEqual(1.0 + 19.0 * 0.125, oracle.value_of(RATIO, 0.5), places=12)
        self.assertEqual(20.0, oracle.value_of(RATIO, 1.0))
        self.assertAlmostEqual(0.5, oracle.travel_of(RATIO, 3.375), places=12)

    def test_the_faders_knots(self):
        for travel, db in ((1.0, 6.0), (0.7, 0.0), (0.5, -12.0), (0.2, -40.0), (0.02, -60.0)):
            self.assertEqual(db, oracle.value_of(VOLUME, travel), travel)
            self.assertEqual(travel, oracle.travel_of(VOLUME, db), db)
        self.assertAlmostEqual(3.0, oracle.value_of(VOLUME, 0.85), places=9)  # straight lines in dB between the knots
        self.assertAlmostEqual(-6.0, oracle.value_of(VOLUME, 0.6), places=9)
        self.assertAlmostEqual(-50.0, oracle.value_of(VOLUME, 0.11), places=9)

    def test_the_fader_is_silent_below_its_last_knot(self):
        for travel in (0.0, 0.01, 0.0199999):
            self.assertEqual(-math.inf, oracle.value_of(VOLUME, travel))
            self.assertEqual(0.0, oracle.fader_gain(travel))
        self.assertEqual(0.0, oracle.travel_of(VOLUME, -math.inf))
        self.assertEqual(0.02, oracle.travel_of(VOLUME, -75.0))  # under −60 dB and not silence: the bottom knot

    def test_the_engines_fader_law_answers_a_linear_gain(self):
        self.assertAlmostEqual(1.0, oracle.fader_gain(0.7), places=12)
        self.assertAlmostEqual(10.0 ** (6.0 / 20.0), oracle.fader_gain(1.0), places=12)
        self.assertAlmostEqual(10.0 ** (-12.0 / 20.0), oracle.fader_gain(0.5), places=12)
        self.assertAlmostEqual(0.001, oracle.fader_gain(0.02), places=12)
        self.assertEqual(0.0, oracle.gain_of_db(-math.inf))
        self.assertAlmostEqual(0.5011872336, oracle.gain_of_db(-6.0), places=9)
        # In the engine's unit a law answers what the document's value means there.
        self.assertEqual(oracle.fader_gain(0.6), oracle.engine_value_of(VOLUME, 0.6))
        self.assertEqual(oracle.value_of(FREQUENCY, 0.6), oracle.engine_value_of(FREQUENCY, 0.6))

    def test_each_law_and_its_inverse_agree(self):
        for scale in SCALES:
            for step in range(101):
                travel = step / 100.0
                if scale is VOLUME and travel < 0.02:
                    continue  # silence has one travel
                self.assertAlmostEqual(travel, oracle.travel_of(scale, oracle.value_of(scale, travel)), places=9)

    def test_a_travel_or_a_value_outside_is_held_to_the_nearer_end(self):
        for scale in SCALES:
            self.assertEqual(oracle.value_of(scale, 1.0), oracle.value_of(scale, 1.5))
            self.assertEqual(oracle.value_of(scale, 0.0), oracle.value_of(scale, -0.5))
            self.assertEqual(1.0, oracle.travel_of(scale, scale.high * 2.0 + 1000.0))
        self.assertEqual(0.0, oracle.travel_of(PAN, -250.0))
        self.assertEqual(0.0, oracle.travel_of(FREQUENCY, 1.0))

    def test_a_logarithmic_range_starts_above_zero(self):
        with self.assertRaises(ValueError):
            oracle.value_of(oracle.Scale(oracle.LOGARITHMIC, 0.0, 10.0), 0.5)


class BendTest(unittest.TestCase):
    def test_a_bend_starts_at_0_ends_at_1_and_never_falls(self):
        chance = random.Random(3)
        for bend in list(BENDS) + [(chance.random(), chance.random()) for _ in range(1000)]:
            self.assertEqual(0.0, oracle.bend_at(bend, 0.0))
            self.assertAlmostEqual(1.0, oracle.bend_at(bend, 1.0), places=12)
            heights = [oracle.bend_at(bend, place) for place in PLACES]
            for earlier, later in zip(heights, heights[1:]):
                self.assertGreaterEqual(later, earlier - 1e-12, bend)
            self.assertTrue(all(-1e-12 <= height <= 1.0 + 1e-12 for height in heights), bend)

    def test_straight_is_the_diagonal(self):
        self.assertEqual((0.5, 0.5), oracle.STRAIGHT)
        for place in PLACES:
            self.assertAlmostEqual(place, oracle.bend_at(oracle.STRAIGHT, place), places=12)

    def test_the_fixture_bends_are_eleven_and_distinct(self):
        self.assertEqual(11, len(BENDS))
        self.assertEqual(11, len(set(BENDS)))
        self.assertIn(oracle.STRAIGHT, BENDS)
        for corner in ((0.0, 0.0), (0.0, 1.0), (1.0, 0.0), (1.0, 1.0)):
            self.assertIn(corner, BENDS)
        for middle in ((0.5, 0.0), (0.5, 1.0), (0.0, 0.5), (1.0, 0.5)):
            self.assertIn(middle, BENDS)

    def test_the_segment_is_the_quadratic_with_that_control_point(self):
        # The curve (2(1−t)t·x + t², 2(1−t)t·y + t²) by its own parameter: `bend_at` inverts the first coordinate.
        chance = random.Random(4)
        for bend in list(BENDS) + [(chance.random(), chance.random()) for _ in range(200)]:
            x, y = bend
            for step in range(33):
                t = step / 32.0
                place = 2.0 * (1.0 - t) * t * x + t * t
                height = 2.0 * (1.0 - t) * t * y + t * t
                self.assertAlmostEqual(height, oracle.bend_at(bend, place), places=7, msg=str((bend, t)))

    def test_a_splits_two_parts_equal_the_whole(self):
        chance = random.Random(5)
        for bend in list(BENDS) + [(chance.random(), chance.random()) for _ in range(200)]:
            for cut in NINE:
                left, right = oracle.split(bend, cut)
                for part in (left, right):
                    self.assertTrue(0.0 <= part[0] <= 1.0 and 0.0 <= part[1] <= 1.0, (bend, cut, part))
                height = oracle.bend_at(bend, cut)
                for place in PLACES:
                    whole = oracle.bend_at(bend, place)
                    if place <= cut:
                        parts = height * oracle.bend_at(left, place / cut)
                    else:
                        parts = height + (1.0 - height) * oracle.bend_at(right, (place - cut) / (1.0 - cut))
                    self.assertAlmostEqual(whole, parts, delta=TRAVEL, msg=str((bend, cut, place)))

    def test_a_part_without_length_or_without_height_is_straight(self):
        for bend in BENDS:
            self.assertEqual(oracle.STRAIGHT, oracle.split(bend, 0.0)[0])
            self.assertEqual(oracle.STRAIGHT, oracle.split(bend, 1.0)[1])
            whole_left, _ = oracle.split(bend, 1.0)
            _, whole_right = oracle.split(bend, 0.0)
            for place in PLACES:
                self.assertAlmostEqual(oracle.bend_at(bend, place), oracle.bend_at(whole_left, place), delta=TRAVEL)
                self.assertAlmostEqual(oracle.bend_at(bend, place), oracle.bend_at(whole_right, place), delta=TRAVEL)

    def test_the_handle_stands_on_the_curve_at_the_middle(self):
        self.assertEqual(0.5, oracle.handle(oracle.STRAIGHT))
        self.assertAlmostEqual(0.25, oracle.handle((0.5, 0.0)), places=12)  # a slow start
        self.assertAlmostEqual(0.75, oracle.handle((0.5, 1.0)), places=12)
        for bend in BENDS:
            self.assertEqual(oracle.bend_at(bend, 0.5), oracle.handle(bend))

    def test_moulded_reaches_its_height_where_it_can_and_keeps_x(self):
        for bend in BENDS:
            lowest, highest = oracle.handle((bend[0], 0.0)), oracle.handle((bend[0], 1.0))
            for step in range(1, 8):
                height = lowest + (highest - lowest) * step / 8.0
                moulded = oracle.moulded(bend, height)
                self.assertEqual(bend[0], moulded[0])
                self.assertAlmostEqual(height, oracle.handle(moulded), places=9, msg=str((bend, height)))

    def test_moulded_stops_at_the_box_where_it_cannot(self):
        for bend in BENDS:
            self.assertEqual((bend[0], 0.0), oracle.moulded(bend, 0.0))
            self.assertEqual((bend[0], 1.0), oracle.moulded(bend, 1.0))
            self.assertEqual((bend[0], 0.0), oracle.moulded(bend, -3.0))
            self.assertEqual((bend[0], 1.0), oracle.moulded(bend, 3.0))
        # On a stretch that was never split the handle travels from a quarter to three quarters of the height.
        self.assertAlmostEqual(0.25, oracle.handle(oracle.moulded(oracle.STRAIGHT, 0.1)), places=12)
        self.assertAlmostEqual(0.75, oracle.handle(oracle.moulded(oracle.STRAIGHT, 0.9)), places=12)

    def test_a_bend_lies_in_the_unit_square(self):
        for bend in ((-0.1, 0.5), (0.5, 1.1), (math.nan, 0.5)):
            with self.assertRaises(ValueError):
                oracle.bend_at(bend, 0.5)


if __name__ == "__main__":
    unittest.main()
