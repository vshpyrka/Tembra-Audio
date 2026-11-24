"""Tests of tools/effects_oracle.py and tools/make-effect-fixtures.py (feature 013, T007): the oracle against the
claims of specs/013-track-effects/contracts/effect-dsp.md, and the two generated fixture files against the oracle. Run
with `python3 -m unittest discover -s app/tools/tests` from the repository root (or `-s tools/tests` from app/)."""
from __future__ import annotations

import cmath
import importlib.util
import io
import math
import os
import subprocess
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

TOOLS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(TOOLS))

import effects_oracle as oracle  # noqa: E402  (the path above comes first)

CHARACTERS = (oracle.TUBE, oracle.TAPE, oracle.CLIP)
DRIVE_STEPS = [step / 20.0 for step in range(21)]  # 0…1 in steps of 0.05


def load_generator():
    spec = importlib.util.spec_from_file_location("make_effect_fixtures", TOOLS / "make-effect-fixtures.py")
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module  # NamedTuple classes resolve their annotations through sys.modules
    spec.loader.exec_module(module)
    return module


class EqualiserTest(unittest.TestCase):
    def test_a_flat_equaliser_is_0_db_at_the_31_third_octave_frequencies(self):
        self.assertEqual(31, len(oracle.THIRD_OCTAVE_HZ))
        self.assertEqual((20.0, 20000.0), (oracle.THIRD_OCTAVE_HZ[0], oracle.THIRD_OCTAVE_HZ[-1]))
        flat = oracle.default_of(oracle.EQ)
        # The effect skips a Bell or a shelf at 0 dB, so the level is 0 dB by rule...
        self.assertEqual([], oracle.eq_sections(flat))
        for hz in oracle.THIRD_OCTAVE_HZ:
            self.assertEqual(0.0, oracle.eq_level_db(flat, hz))
        # ...and the filters it skips change nothing either: the cookbook's formulas give 0 dB at a gain of 0 dB.
        for band in oracle.bands_of(flat):
            sections = oracle.band_sections(band.type, band.hz, band.gain_db, band.q, band.slope)
            for hz in oracle.THIRD_OCTAVE_HZ:
                self.assertAlmostEqual(0.0, oracle.level_db(sections, hz), delta=1e-9)

    def test_the_contracts_magnitude_formula_is_the_filter_on_the_unit_circle(self):
        """The levels are taken from H(z) on the unit circle; the contract's closed formula is the same quantity and
        agrees within 0.001 dB, except where its terms cancel (magnitude_squared says where)."""
        bands = [
            (oracle.BELL, 1000.0, 6.0, 1.0, oracle.SLOPE_12),
            (oracle.BELL, 100.0, -18.0, 12.0, oracle.SLOPE_12),
            (oracle.BELL, 20.0, 18.0, 0.3, oracle.SLOPE_12),
            (oracle.NOTCH, 900.0, 0.0, 0.3, oracle.SLOPE_12),
            (oracle.LOW_SHELF, 90.0, 6.0, 1.0, oracle.SLOPE_12),
            (oracle.HIGH_SHELF, 12000.0, -18.0, 1.0, oracle.SLOPE_12),
            (oracle.LOW_CUT, 80.0, 0.0, 1.0, oracle.SLOPE_24),
            (oracle.HIGH_CUT, 5000.0, 0.0, 1.0, oracle.SLOPE_12),
        ]
        for band in bands:
            sections = oracle.band_sections(*band)
            for hz in oracle.THIRD_OCTAVE_HZ:
                self.assertAlmostEqual(oracle.level_db(sections, hz), oracle.level_db_as_written(sections, hz), delta=0.001)
        # One section by hand, away from any cancellation: both routes give the transfer function's squared size.
        section = oracle.peaking(1000.0, 6.0, 1.0)
        z1 = cmath.exp(-2j * math.pi * 3150.0 / oracle.RATE)
        by_hand = (section.b0 + section.b1 * z1 + section.b2 * z1**2) / (1.0 + section.a1 * z1 + section.a2 * z1**2)
        self.assertAlmostEqual(abs(by_hand) ** 2, oracle.response_power(section, 3150.0), delta=1e-12)
        self.assertAlmostEqual(abs(by_hand) ** 2, oracle.magnitude_squared(section, 3150.0), delta=1e-12)

    def test_a_bell_has_its_gain_at_its_frequency_and_a_shelf_half_of_it(self):
        for gain in (-18.0, -2.5, 6.0, 18.0):
            self.assertAlmostEqual(gain, oracle.level_db([oracle.peaking(1000.0, gain, 1.2)], 1000.0), delta=1e-9)
            self.assertAlmostEqual(gain / 2.0, oracle.level_db([oracle.low_shelf(1000.0, gain)], 1000.0), delta=1e-9)
            self.assertAlmostEqual(gain / 2.0, oracle.level_db([oracle.high_shelf(1000.0, gain)], 1000.0), delta=1e-9)
            self.assertAlmostEqual(gain, oracle.level_db([oracle.low_shelf(1000.0, gain)], 20.0), delta=0.05)
            self.assertAlmostEqual(0.0, oracle.level_db([oracle.low_shelf(1000.0, gain)], 20000.0), delta=0.05)
            self.assertAlmostEqual(gain, oracle.level_db([oracle.high_shelf(1000.0, gain)], 20000.0), delta=0.05)
            self.assertAlmostEqual(0.0, oracle.level_db([oracle.high_shelf(1000.0, gain)], 20.0), delta=0.05)

    def test_a_cut_is_butterworth_with_one_section_at_12_and_two_at_24_db_per_octave(self):
        self.assertEqual((0.7071,), oracle.BUTTERWORTH_Q[oracle.SLOPE_12])
        self.assertEqual((0.5412, 1.3066), oracle.BUTTERWORTH_Q[oracle.SLOPE_24])
        for band_type, octave_away in ((oracle.LOW_CUT, 500.0), (oracle.HIGH_CUT, 2000.0)):
            gentle = oracle.band_sections(band_type, 1000.0, 0.0, 1.0, oracle.SLOPE_12)
            steep = oracle.band_sections(band_type, 1000.0, 0.0, 1.0, oracle.SLOPE_24)
            self.assertEqual((1, 2), (len(gentle), len(steep)))
            # 3 dB down at the frequency; an octave into the cut a Butterworth of order n is 10·log10(1 + 2^2n) down.
            self.assertAlmostEqual(-3.01, oracle.level_db(gentle, 1000.0), delta=0.01)
            self.assertAlmostEqual(-3.01, oracle.level_db(steep, 1000.0), delta=0.01)
            self.assertAlmostEqual(-10.0 * math.log10(1.0 + 2.0 ** 4), oracle.level_db(gentle, octave_away), delta=0.15)
            self.assertAlmostEqual(-10.0 * math.log10(1.0 + 2.0 ** 8), oracle.level_db(steep, octave_away), delta=0.3)

    def test_a_notch_is_silent_at_its_frequency_and_the_level_has_a_floor(self):
        self.assertEqual(oracle.LEVEL_FLOOR_DB, oracle.level_db([oracle.notch(1000.0, 1.0)], 1000.0))
        self.assertAlmostEqual(0.0, oracle.level_db([oracle.notch(1000.0, 12.0)], 20.0), delta=0.01)
        self.assertEqual(oracle.LEVEL_FLOOR_DB, oracle.level_db(oracle.band_sections(oracle.LOW_CUT, 20000.0, 0.0, 1.0, oracle.SLOPE_24), 20.0))

    def test_a_band_reads_only_the_settings_of_its_type(self):
        def level(band):
            return [oracle.eq_level_db(oracle.eq(band1=band), hz) for hz in oracle.THIRD_OCTAVE_HZ]

        self.assertEqual(level(oracle.band(oracle.LOW_CUT, 80.0)), level(oracle.band(oracle.LOW_CUT, 80.0, gain=18.0, width=12.0)))
        self.assertEqual(level(oracle.band(oracle.NOTCH, 900.0)), level(oracle.band(oracle.NOTCH, 900.0, gain=-18.0, slope=oracle.SLOPE_24)))
        self.assertEqual(
            level(oracle.band(oracle.HIGH_SHELF, 8000.0, gain=6.0)),
            level(oracle.band(oracle.HIGH_SHELF, 8000.0, gain=6.0, width=0.3, slope=oracle.SLOPE_24)),
        )
        self.assertEqual(
            level(oracle.band(oracle.BELL, 400.0, gain=6.0)), level(oracle.band(oracle.BELL, 400.0, gain=6.0, slope=oracle.SLOPE_24))
        )
        self.assertNotEqual(level(oracle.band(oracle.BELL, 400.0, gain=6.0)), level(oracle.band(oracle.BELL, 400.0, gain=6.0, width=2.0)))
        off = oracle.band(oracle.BELL, 400.0, gain=18.0, on=False)
        self.assertEqual([0.0] * 31, level(off))

    def test_the_bands_multiply(self):
        both = oracle.eq(oracle.band(oracle.LOW_SHELF, 100.0, 6.0), oracle.band(oracle.BELL, 400.0, -3.0))
        low = oracle.eq(band1=oracle.band(oracle.LOW_SHELF, 100.0, 6.0))
        bell = oracle.eq(band2=oracle.band(oracle.BELL, 400.0, -3.0))
        for hz in oracle.THIRD_OCTAVE_HZ:
            self.assertAlmostEqual(oracle.eq_level_db(low, hz) + oracle.eq_level_db(bell, hz), oracle.eq_level_db(both, hz), delta=1e-9)

    def test_every_filter_is_stable_over_the_whole_range(self):
        for band_type in range(6):
            for hz in (20.0, 1000.0, 20000.0):
                for gain in (-18.0, 0.0, 18.0):
                    for q in (0.3, 1.0, 12.0):
                        for slope in (oracle.SLOPE_12, oracle.SLOPE_24):
                            for section in oracle.band_sections(band_type, hz, gain, q, slope):
                                self.assertLess(abs(section.a2), 1.0)
                                self.assertLess(abs(section.a1), 1.0 + section.a2)


class CompressorTest(unittest.TestCase):
    def test_ratio_1_is_the_identity(self):
        for threshold in (-60.0, -18.0, 0.0):
            for knee in (0.0, 6.0, 24.0):
                for tenth in range(-600, 1):
                    in_db = tenth / 10.0
                    self.assertAlmostEqual(in_db, oracle.compressor_out_db(in_db, threshold, 1.0, knee, 0.0), delta=1e-12)

    def test_the_curve_is_the_input_below_the_knee_and_the_ratio_above_it(self):
        out = lambda in_db: oracle.compressor_out_db(in_db, -18.0, 4.0, 6.0, 0.0)  # noqa: E731  (the default)
        self.assertEqual(-60.0, out(-60.0))
        self.assertEqual(-21.0, out(-21.0))  # the knee's lower end, T − W/2
        self.assertAlmostEqual(-18.5625, out(-18.0), delta=1e-12)  # the middle of the knee
        self.assertAlmostEqual(-17.25, out(-15.0), delta=1e-12)  # the knee's upper end, T + W/(2R) above T
        self.assertAlmostEqual(-13.5, out(0.0), delta=1e-12)  # T + (0 − T)/4
        self.assertAlmostEqual((out(0.0) - out(-12.0)) / 12.0, 1.0 / 4.0, delta=1e-12)

    def test_the_knee_joins_both_lines_without_a_step_and_a_knee_of_0_is_a_corner(self):
        for threshold, ratio, knee in ((-18.0, 4.0, 6.0), (-24.0, 20.0, 24.0), (-6.0, 2.0, 12.0)):
            for edge in (threshold - knee / 2.0, threshold + knee / 2.0):
                below = oracle.compressor_out_db(edge - 1e-9, threshold, ratio, knee, 0.0)
                above = oracle.compressor_out_db(edge + 1e-9, threshold, ratio, knee, 0.0)
                self.assertAlmostEqual(below, above, delta=1e-8)
        self.assertEqual(-18.0, oracle.compressor_out_db(-18.0, -18.0, 4.0, 0.0, 0.0))
        self.assertAlmostEqual(-16.5, oracle.compressor_out_db(-12.0, -18.0, 4.0, 0.0, 0.0), delta=1e-12)

    def test_the_knee_is_one_quadratic_segment_with_its_control_point_at_the_threshold(self):
        # The plot's claim (contract, Compressor, Curve): the knee is exactly the Bézier from (T − W/2, …) over the
        # control point (T, T + M) to (T + W/2, …).
        threshold, ratio, knee, makeup = -20.0, 3.0, 12.0, 5.0
        start, end = threshold - knee / 2.0, threshold + knee / 2.0
        y_start = oracle.compressor_out_db(start, threshold, ratio, knee, makeup)
        y_end = oracle.compressor_out_db(end, threshold, ratio, knee, makeup)
        for step in range(21):
            t = step / 20.0
            x = (1 - t) ** 2 * start + 2 * (1 - t) * t * threshold + t**2 * end
            y = (1 - t) ** 2 * y_start + 2 * (1 - t) * t * (threshold + makeup) + t**2 * y_end
            self.assertAlmostEqual(oracle.compressor_out_db(x, threshold, ratio, knee, makeup), y, delta=1e-9)

    def test_make_up_lifts_the_whole_curve(self):
        for in_db in (-60.0, -18.0, -3.0, 0.0):
            plain = oracle.compressor_out_db(in_db, -18.0, 4.0, 6.0, 0.0)
            self.assertAlmostEqual(plain + 7.5, oracle.compressor_out_db(in_db, -18.0, 4.0, 6.0, 7.5), delta=1e-12)


class DistortionTest(unittest.TestCase):
    def test_drive_0_is_the_identity(self):
        ramp = [(i - 20) / 20.0 for i in range(41)]
        for character in CHARACTERS:
            # The engine skips the shaper at Drive 0, and the formulas agree with it: g = 1, k = 1, S(x) = x.
            self.assertEqual(1.0, oracle.drive_gain(0.0))
            self.assertEqual(1.0, oracle.level_factor(character, 0.0))
            for x in ramp:
                self.assertEqual(x, oracle.saturate(x, character, 0.0))
                self.assertEqual(x, oracle.shaped(x, character, 0.0))
                for mix in (0.0, 0.5, 1.0):
                    self.assertAlmostEqual(x, oracle.distortion_curve(x, character, 0.0, mix), delta=1e-15)
            self.assertAlmostEqual(0.0, oracle.tone_level_change_db(character, 0.0), delta=1e-9)

    def test_mix_0_is_the_identity_at_every_drive(self):
        for character in CHARACTERS:
            for drive in DRIVE_STEPS:
                for x in (-1.0, -0.3, 0.0, 0.25, 1.0):
                    self.assertEqual(x, oracle.distortion_curve(x, character, drive, 0.0))

    def test_a_tone_at_minus_12_db_keeps_its_level_over_the_whole_drive_range(self):
        """FR-023 through the contract's Level paragraph, read like this: the tone is a sine of amplitude 0.25 (the
        "−12 dB" sample the level factor pins, −12.04 dBFS) at Mix 100 %, Tone 20 kHz and Output 0 dB; its level is the
        RMS of what leaves the shaper once the mean is taken away (the Tube's DC blocker does that; Tape and Clip leave
        none), compared with the RMS of the sine that went in. The peak-to-peak is held, so the level can only move
        between −0.45 dB (the 5 % taken off once the character is in) and a square wave's gain over a sine."""
        lowest, highest = math.inf, -math.inf
        for character in CHARACTERS:
            for drive in DRIVE_STEPS:
                change = oracle.tone_level_change_db(character, drive)
                self.assertGreaterEqual(change, -0.6, f"{oracle.CHARACTER_NAMES[character]} at drive {drive}")
                self.assertLessEqual(change, 2.6, f"{oracle.CHARACTER_NAMES[character]} at drive {drive}")
                lowest, highest = min(lowest, change), max(highest, change)
        # The contract's own figures: −0.45 to +2.3 dB over the whole range.
        self.assertAlmostEqual(-0.45, lowest, delta=0.01)
        self.assertAlmostEqual(2.3, highest, delta=0.05)

    def test_the_level_factor_holds_the_tones_peak_to_peak(self):
        for character in CHARACTERS:
            for drive in DRIVE_STEPS[1:]:
                swing = oracle.shaped(oracle.FIXED_POINT, character, drive) - oracle.shaped(-oracle.FIXED_POINT, character, drive)
                self.assertAlmostEqual(2.0 * oracle.FIXED_POINT * (1.0 - 0.05 * oracle.softening(drive)), swing, delta=1e-12)

    def test_the_saturator_is_a_line_a_parabola_and_a_flat_top(self):
        for w in (0.25, 0.5, 1.0):
            self.assertEqual(0.3 * (1.0 - w), oracle.unit_saturator(0.3 * (1.0 - w), w))  # the line
            self.assertAlmostEqual(1.0 - w, oracle.unit_saturator(1.0 - w + 1e-12, w), delta=1e-9)  # joined to the knee
            self.assertAlmostEqual(1.0, oracle.unit_saturator(1.0 + w - 1e-12, w), delta=1e-9)  # joined to the top
            self.assertAlmostEqual(1.0 - w / 4.0, oracle.unit_saturator(1.0, w), delta=1e-12)  # the knee's middle
            self.assertEqual(1.0, oracle.unit_saturator(5.0, w))
        self.assertEqual(0.4, oracle.unit_saturator(0.4, 0.0))
        self.assertEqual(1.0, oracle.unit_saturator(1.7, 0.0))

    def test_the_characters_are_the_contracts_table(self):
        self.assertEqual(0.4, oracle.softening(0.1))
        self.assertEqual(1.0, oracle.softening(0.25))
        self.assertEqual(1.0, oracle.softening(1.0))
        self.assertAlmostEqual(10.0 ** 1.5, oracle.drive_gain(1.0), delta=1e-12)
        self.assertEqual(oracle.Shape(0.7, 1.0, 1.0, 0.5), oracle.shape_of(oracle.TUBE, 0.5))
        self.assertEqual(oracle.Shape(1.0, 1.0, 1.0, 1.0), oracle.shape_of(oracle.TAPE, 0.5))
        self.assertEqual(oracle.Shape(1.0, 1.0, 0.0, 0.0), oracle.shape_of(oracle.CLIP, 0.5))
        for u in (0.1, 0.6, 1.4, 3.0):
            for character in (oracle.TAPE, oracle.CLIP):  # even on both sides
                self.assertEqual(oracle.saturate(u, character, 0.6), -oracle.saturate(-u, character, 0.6))
        self.assertEqual(0.7, oracle.saturate(9.0, oracle.TUBE, 0.6))  # the Tube is lopsided: a lower ceiling above
        self.assertEqual(-1.0, oracle.saturate(-9.0, oracle.TUBE, 0.6))

    def test_the_curve_never_falls_as_the_input_rises(self):
        for character in CHARACTERS:
            for drive in DRIVE_STEPS:
                outputs = [oracle.distortion_curve((i - 200) / 200.0, character, drive, 1.0) for i in range(401)]
                self.assertTrue(all(b >= a for a, b in zip(outputs, outputs[1:])))


class ReverbTest(unittest.TestCase):
    def test_the_ring_runs_from_the_pre_delay_at_the_height_of_mix_to_60_db_down_after_decay(self):
        ring = oracle.ring_curve(pre_delay_ms=20.0, decay=1.8, mix=0.25)
        self.assertEqual(24, len(ring))
        self.assertEqual((0.02, 0.25), ring[0])
        self.assertAlmostEqual(0.02 + 1.8, ring[-1][0], delta=1e-12)
        self.assertAlmostEqual(0.25 / 1000.0, ring[-1][1], delta=1e-12)
        self.assertTrue(all(later[0] > earlier[0] and later[1] < earlier[1] for earlier, later in zip(ring, ring[1:])))
        self.assertAlmostEqual(oracle.ring_level(0.9, 1.8, 0.25), 0.25 * 10.0 ** -1.5, delta=1e-12)

    def test_the_highs_die_sooner_with_damping_and_never_in_under_a_tenth_of_a_second(self):
        self.assertEqual(1.8, oracle.decay_high(1.8, 0.0))
        self.assertAlmostEqual(1.8 * (1.0 - 0.85 * 0.4), oracle.decay_high(1.8, 0.4), delta=1e-12)
        self.assertAlmostEqual(1.5, oracle.decay_high(10.0, 1.0), delta=1e-12)
        self.assertEqual(0.1, oracle.decay_high(0.2, 1.0))
        self.assertEqual(oracle.ring_curve(20.0, 1.8, 0.25), oracle.ring_curve(20.0, oracle.decay_high(1.8, 0.0), 0.25))

    def test_a_pass_of_a_line_costs_decays_level_at_0_hz_and_1_khz_and_the_highs_at_6_khz(self):
        # T174: Damping shortens the high pitches only. Over both ranges, the shortest and the longest line, three rates.
        worst_shoulder = 0.0
        for rate in (44100.0, 48000.0, 96000.0):
            pitches = [20.0 * (0.49 * rate / 20.0) ** (i / 60.0) for i in range(61)]
            for line_seconds in (0.029, 0.042, 0.056):
                for step in range(13):
                    decay = 0.2 * 50.0 ** (step / 12.0)
                    for damping in (0.0, 0.2, 0.4, 0.55, 0.8, 0.95, 1.0):
                        low = oracle.pass_db(line_seconds, decay)
                        high = oracle.pass_db(line_seconds, oracle.decay_high(decay, damping))
                        section = oracle.absorption(line_seconds, decay, damping, rate)
                        where = f"rate {rate}, line {line_seconds} s, decay {decay} s, damping {damping}"
                        self.assertTrue(abs(section.a2) < 1.0 and abs(section.a1) < 1.0 + section.a2, where)  # stable
                        self.assertAlmostEqual(low, oracle.level_db([section], 0.0, rate), delta=1e-9, msg=where)
                        self.assertAlmostEqual(low, oracle.level_db([section], 1000.0, rate), delta=1e-9, msg=where)
                        self.assertAlmostEqual(high, oracle.level_db([section], 6000.0, rate), delta=1e-9, msg=where)
                        levels = [oracle.level_db([section], hz, rate) for hz in pitches]
                        self.assertLess(max(levels), 0.0, where)  # under unity at every pitch: the ring falls everywhere
                        worst_shoulder = max(worst_shoulder, (max(levels) - low) / -low)
                        for hz, level in zip(pitches, levels):
                            if hz > 6000.0:  # the highs share one decay: never slower than at 6 kHz, at most 15 % faster
                                self.assertLessEqual(level, high + 1e-9, where)
                                self.assertGreaterEqual(level, 1.15 * high, where)
        # The shoulder under 1 kHz, where a pass costs a little less than decay's level: inside SC-003's 15 %.
        self.assertLess(worst_shoulder, 0.12)
        self.assertGreater(worst_shoulder, 0.05)  # and it is there: the price of the slope above 1

    def test_without_damping_the_absorption_is_a_gain(self):
        section = oracle.absorption(0.04, 1.8, 0.0)
        for hz in (0.0, 100.0, 1000.0, 6000.0, 20000.0):
            self.assertAlmostEqual(oracle.pass_db(0.04, 1.8), oracle.level_db([section], hz), delta=1e-9)
        self.assertAlmostEqual(-60.0 * 0.04 / 1.8, oracle.pass_db(0.04, 1.8), delta=1e-15)


class DelayTest(unittest.TestCase):
    def test_echo_n_is_mix_times_feedback_to_the_n_minus_1(self):
        for mix, feedback in ((0.3, 0.35), (1.0, 0.95), (0.25, 0.55), (0.35, 0.45)):
            drawn = oracle.echoes(500.0, feedback, mix)
            self.assertEqual(6, len(drawn))
            for n, (at, height) in enumerate(drawn, start=1):
                self.assertEqual(n * 500.0, at)
                self.assertAlmostEqual(mix * feedback ** (n - 1), height, delta=1e-15)

    def test_an_echo_below_the_floor_and_every_later_one_is_left_out_and_six_are_the_most(self):
        self.assertEqual([(110.0, 0.35)], oracle.echoes(110.0, 0.0, 0.35))  # no feedback: one echo
        self.assertEqual([], oracle.echoes(500.0, 0.5, 0.0))  # no mix: none
        self.assertEqual(3, len(oracle.echoes(500.0, 0.1, 0.5)))  # 0.5, 0.05, 0.005, then 0.0005
        self.assertEqual(6, len(oracle.echoes(2000.0, 0.95, 1.0)))
        self.assertEqual(12000.0, oracle.echoes(2000.0, 0.95, 1.0)[-1][0])

    def test_the_ten_note_values(self):
        self.assertEqual(["1/2", "1/4", "1/8", "1/16", "1/4.", "1/8.", "1/16.", "1/4T", "1/8T", "1/16T"], [label for label, _ in oracle.NOTE_VALUES])
        lengths = dict(oracle.NOTE_VALUES)
        self.assertEqual((2.0, 1.0, 0.5, 0.25), (lengths["1/2"], lengths["1/4"], lengths["1/8"], lengths["1/16"]))
        for plain in ("1/4", "1/8", "1/16"):
            self.assertEqual(1.5 * lengths[plain], lengths[plain + "."])  # dotted: half as long again
            self.assertAlmostEqual(2.0 * lengths[plain], 3.0 * lengths[plain + "T"], delta=1e-15)  # triplet: three in the time of two

    def test_a_delay_in_time_follows_the_tempo_and_the_signature(self):
        quarter, half = 1.0, 2.0
        self.assertEqual(500.0, oracle.echo_time_ms(1.0, 350.0, quarter, 120.0, 4))
        self.assertEqual(250.0, oracle.echo_time_ms(1.0, 350.0, quarter, 240.0, 4))
        self.assertEqual(350.0, oracle.echo_time_ms(0.0, 350.0, quarter, 120.0, 4))  # free: the stored time
        # A quarter note is two beats where the signature counts eighths; the contract's longest case is 6 s.
        self.assertEqual(2.0, oracle.note_beats(quarter, 8))
        self.assertEqual(4.0, oracle.note_beats(half, 8))
        self.assertEqual(6000.0, oracle.echo_time_ms(1.0, 350.0, half, 40.0, 8))


class AxisTest(unittest.TestCase):
    def test_the_plots_axes(self):
        self.assertEqual(0.0, oracle.frequency_x(20.0))
        self.assertAlmostEqual(1.0, oracle.frequency_x(20000.0), delta=1e-12)
        self.assertAlmostEqual(2.0 / 3.0, oracle.frequency_x(2000.0), delta=1e-12)
        self.assertEqual(0.5, oracle.decibel_y(0.0, oracle.EQ_LOW_DB, oracle.EQ_HIGH_DB))
        self.assertEqual(1.0, oracle.decibel_y(18.0, oracle.EQ_LOW_DB, oracle.EQ_HIGH_DB))
        self.assertEqual(0.7, oracle.decibel_y(-18.0, oracle.COMPRESSOR_LOW_DB, oracle.COMPRESSOR_HIGH_DB))
        self.assertEqual(0.5, oracle.time_x(3.0))
        self.assertEqual(1.0, oracle.time_x(12.0))
        self.assertGreater(oracle.time_x(0.02), 0.04)  # a 20 ms pre-delay stands apart from the left edge
        self.assertLess(oracle.time_x(10.2), 1.0)  # the longest ring with the longest pre-delay ends inside the plot
        self.assertEqual(0.5, oracle.beats_x(2.0))
        self.assertEqual(1.0, oracle.beats_x(8.0))
        self.assertEqual((0.0, 0.5, 1.0), (oracle.sample_xy(-1.0), oracle.sample_xy(0.0), oracle.sample_xy(1.0)))

    def test_every_axis_has_its_inverse(self):
        for x in (0.0, 0.1, 0.37, 0.5, 0.99, 1.0):
            self.assertAlmostEqual(x, oracle.frequency_x(oracle.frequency_at(x)), delta=1e-12)
            self.assertAlmostEqual(x, oracle.decibel_y(oracle.decibel_at(x, -60.0, 0.0), -60.0, 0.0), delta=1e-12)
            self.assertAlmostEqual(x, oracle.time_x(oracle.time_at(x)), delta=1e-12)
            self.assertAlmostEqual(x, oracle.beats_x(oracle.beats_at(x)), delta=1e-12)


class PresetsTest(unittest.TestCase):
    def test_the_presets_are_the_21_of_fr_061_in_its_order_after_default(self):
        names = {kind: [name for name, _ in presets] for kind, presets in oracle.PRESETS.items()}
        self.assertEqual(["Default", "Warm Tube", "Tape Glue", "Crunch", "Hard Clip"], names[oracle.DISTORTION])
        self.assertEqual(["Default", "Vocal Presence", "Guitar Cut", "Bass Boost", "Low Cut", "Air"], names[oracle.EQ])
        self.assertEqual(["Default", "Gentle Glue", "Vocal Leveller", "Punchy", "Limit Peaks"], names[oracle.COMPRESSOR])
        self.assertEqual(["Default", "Small Room", "Plate", "Large Hall", "Dreamy Space"], names[oracle.REVERB])
        self.assertEqual(["Default", "Slapback", "Quarter Echo", "Dotted Eighth", "Ping-Pong"], names[oracle.DELAY])
        self.assertEqual(21 + 5, sum(len(presets) for presets in oracle.PRESETS.values()))

    def test_the_defaults_are_the_contracts(self):
        self.assertEqual([0.0, 0.35, 8000.0, 1.0, 0.0], oracle.default_of(oracle.DISTORTION))
        self.assertEqual(
            [1.0, 1.0, 100.0, 0.0, 1.0, 0.0, 1.0, 2.0, 400.0, 0.0, 1.0, 0.0, 1.0, 2.0, 2500.0, 0.0, 1.0, 0.0, 1.0, 4.0, 8000.0, 0.0, 1.0, 0.0],
            oracle.default_of(oracle.EQ),
        )
        self.assertEqual([-18.0, 4.0, 10.0, 150.0, 6.0, 0.0], oracle.default_of(oracle.COMPRESSOR))
        self.assertEqual([1.8, 20.0, 0.4, 0.25], oracle.default_of(oracle.REVERB))
        self.assertEqual([1.0, 350.0, 1.0, 0.35, 0.3, 0.0, 0.3], oracle.default_of(oracle.DELAY))

    def test_one_preset_of_each_effect_value_by_value(self):
        presets = {kind: dict(rows) for kind, rows in oracle.PRESETS.items()}
        self.assertEqual([2.0, 0.75, 9000.0, 1.0, -3.0], presets[oracle.DISTORTION]["Hard Clip"])
        self.assertEqual(
            [1.0, 0.0, 80.0, 0.0, 1.0, 1.0, 1.0, 2.0, 450.0, -3.0, 1.4, 0.0, 1.0, 2.0, 3200.0, 4.0, 1.0, 0.0, 1.0, 4.0, 10000.0, 1.5, 1.0, 0.0],
            presets[oracle.EQ]["Guitar Cut"],
        )
        self.assertEqual([-24.0, 3.0, 5.0, 120.0, 8.0, 5.0], presets[oracle.COMPRESSOR]["Vocal Leveller"])
        self.assertEqual([2.4, 35.0, 0.45, 0.38], presets[oracle.REVERB]["Plate"])
        self.assertEqual([1.0, 350.0, 0.75, 0.4, 0.3, 0.0, 0.3], presets[oracle.DELAY]["Dotted Eighth"])
        self.assertEqual([0.0, 110.0, 1.0, 0.0, 0.2, 0.0, 0.35], presets[oracle.DELAY]["Slapback"])

    def test_every_preset_is_whole_in_range_and_differs_from_default(self):
        for kind, presets in oracle.PRESETS.items():
            ranges = oracle.RANGES[kind]
            default = oracle.default_of(kind)
            seen = []
            for name, values in presets:
                self.assertEqual(len(default), len(values), name)
                for index, value in enumerate(values):
                    limits = ranges[index % len(ranges)]
                    self.assertTrue(limits.low <= value <= limits.high, f"{name}: {limits.name} {value}")
                self.assertNotIn(values, seen, name)  # no two presets of an effect are the same
                seen.append(values)
            self.assertEqual(default, presets[0][1])
        note_lengths = [quarter_notes for _, quarter_notes in oracle.NOTE_VALUES]
        for _, values in oracle.PRESETS[oracle.DELAY]:
            self.assertIn(values[2], note_lengths)


class FixturesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.generator = load_generator()

    def run_main(self, args: list) -> tuple:
        out = io.StringIO()
        with redirect_stdout(out):
            code = self.generator.main(args)
        return code, out.getvalue()

    def test_both_fixture_files_are_up_to_date(self):
        self.assertEqual([], self.generator.stale(), "run `python3 tools/make-effect-fixtures.py` from app/ and commit both files")
        self.assertEqual((0, ""), self.run_main(["--check"]))

    def test_the_tool_runs_from_app_as_the_documents_say(self):
        result = subprocess.run(
            [sys.executable, "tools/make-effect-fixtures.py", "--check"], cwd=TOOLS.parent, capture_output=True, text=True
        )
        self.assertEqual((0, "", ""), (result.returncode, result.stdout, result.stderr))

    def test_check_finds_a_stale_or_missing_file_and_writes_nothing(self):
        with tempfile.TemporaryDirectory() as root:
            self.assertEqual(1, self.run_main(["--check", "--root", root])[0])  # nothing there yet
            self.assertEqual([], os.listdir(root))
            code, said = self.run_main(["--root", root])
            self.assertEqual(0, code)
            self.assertEqual(2, said.count("wrote "))
            self.assertEqual((0, ""), self.run_main(["--check", "--root", root]))
            self.assertEqual(2, self.run_main(["--root", root])[1].count("up to date: "))

            header = Path(root, self.generator.CPP_PATH)
            fresh = header.read_text(encoding="utf-8")
            edited = fresh.replace("{{0.5412, 1.3066}}", "{{0.5412, 1.3067}}")
            self.assertNotEqual(fresh, edited)
            header.write_text(edited, encoding="utf-8")
            code, said = self.run_main(["--check", "--root", root])
            self.assertEqual(1, code)
            self.assertIn("stale: " + self.generator.CPP_PATH, said)
            self.assertNotIn(self.generator.KOTLIN_PATH, said)
            self.assertEqual(edited, header.read_text(encoding="utf-8"))  # --check wrote nothing

            self.assertEqual(0, self.run_main(["--root", root])[0])
            self.assertEqual(fresh, header.read_text(encoding="utf-8"))

    def test_the_same_run_gives_the_same_text(self):
        self.assertEqual(self.generator.outputs(), self.generator.outputs())

    def test_a_file_is_stale_by_its_words_or_by_a_number_beyond_nine_digits(self):
        same = self.generator.same
        text = 'val q = doubleArrayOf(0.123456789012, -3.010372071, -105.780019745,\n    1.5e-7) // "Bell 20 Hz", 24 values'
        self.assertTrue(same(text, text))
        # Another C library's sine: the last digit of a coefficient, the last of a level, 1e-9 of a large level.
        self.assertTrue(same(text, text.replace("0.123456789012", "0.123456789013")))
        self.assertTrue(same(text, text.replace("-3.010372071", "-3.010372072")))
        self.assertTrue(same(text, text.replace("-105.780019745", "-105.780019845")))
        self.assertTrue(same(text, text.replace("-3.010372071,", "-3.01037207,\n   ")))  # a zero dropped, a line moved
        self.assertFalse(same(text, text.replace("0.123456789012", "0.123456799012")))
        self.assertFalse(same(text, text.replace("-105.780019745", "-105.780029745")))
        self.assertFalse(same(text, text.replace("1.5e-7", "1.5e-6")))
        self.assertFalse(same(text, text.replace("Bell", "Bowl")))
        self.assertFalse(same(text, text.replace("24 values", "25 values")))
        self.assertFalse(same(text, text + " 0.5"))

    def test_numbers_are_written_to_be_read_back(self):
        double_text, float_text = self.generator.double_text, self.generator.float_text
        self.assertEqual("0.3", double_text(0.1 + 0.2))
        self.assertEqual("-60.0", double_text(-60.0))
        self.assertEqual("0.0", double_text(-1e-17))
        self.assertEqual("4.64070481491e-5", double_text(4.64070481491e-05))
        self.assertEqual("0.666666666667", double_text(2.0 / 3.0))
        self.assertRaises(ValueError, double_text, math.inf)
        self.assertEqual("0.35f", float_text(0.35))
        self.assertEqual("20000.0f", float_text(20000.0))
        self.assertEqual("-18.0f", float_text(-18.0))
        self.assertEqual("0.0f", float_text(0.0))
        self.assertEqual("0.6666667f", float_text(2.0 / 3.0))
        self.assertEqual("0.16666667f", float_text(1.0 / 6.0))

    def test_the_cases_hold_every_default_every_preset_and_both_ends_of_every_setting(self):
        generator = self.generator
        cases = {
            oracle.DISTORTION: [values for _, values in generator.DISTORTION_CASES],
            oracle.EQ: [values for _, values in generator.EQ_CASES],
            oracle.COMPRESSOR: [values for _, values in generator.COMPRESSOR_CASES],
            oracle.REVERB: [values for _, values in generator.REVERB_CASES],
            oracle.DELAY: [values for _, values, _, _ in generator.DELAY_CASES],
        }
        for kind, rows in cases.items():
            for name, values in oracle.PRESETS[kind]:
                self.assertIn(values, rows, f"{oracle.EFFECT_NAMES[kind]}: {name}")
            ranges = oracle.RANGES[kind]
            for position, limits in enumerate(ranges):
                met = {values[index] for values in rows for index in range(position, len(values), len(ranges))}
                self.assertIn(limits.low, met, f"{oracle.EFFECT_NAMES[kind]}: no case at the lowest {limits.name}")
                self.assertIn(limits.high, met, f"{oracle.EFFECT_NAMES[kind]}: no case at the highest {limits.name}")
        types = {band.type for values in cases[oracle.EQ] for band in oracle.bands_of(values)}
        self.assertEqual(set(range(6)), types)
        self.assertEqual({length for _, length in oracle.NOTE_VALUES}, {values[2] for values in cases[oracle.DELAY]})
        self.assertEqual(set(range(6)), {band[0] for band in generator.BIQUAD_BANDS})
        self.assertEqual({40.0, 120.0, 240.0}, {tempo for _, _, tempo, _ in generator.DELAY_CASES})

    def test_the_contracts_closed_formula_gives_every_level_of_the_fixtures(self):
        """A plot or a test that evaluates the contract's |H|² as it is written, in double precision, is within
        0.001 dB of every level the fixtures hold: no case sits where that formula loses its precision."""
        generator = self.generator
        filters = [oracle.band_sections(*band) for band in generator.BIQUAD_BANDS]
        filters += [oracle.eq_sections(values) for _, values in generator.EQ_CASES]
        worst = max(
            abs(oracle.level_db_as_written(sections, hz) - oracle.level_db(sections, hz))
            for sections in filters
            for hz in oracle.THIRD_OCTAVE_HZ
        )
        self.assertLessEqual(worst, generator.AS_WRITTEN_DB)
        for _, values in generator.EQ_CASES:  # and every equaliser's level can be measured on a rendered sine
            self.assertGreaterEqual(min(oracle.eq_level_db(values, hz) for hz in oracle.THIRD_OCTAVE_HZ), -100.0)

    def test_the_two_files_stand_alone_and_hold_the_same_tables(self):
        texts = self.generator.outputs()
        header, kotlin = texts[self.generator.CPP_PATH], texts[self.generator.KOTLIN_PATH]
        self.assertNotIn("\nimport ", kotlin)  # the Kotlin standard library only
        self.assertIn("\npackage audio.tembra.core.effects\n", kotlin)
        self.assertIn("\ninternal object EffectFixtures {\n", kotlin)
        includes = [line for line in header.splitlines() if line.startswith("#include")]
        self.assertEqual(["#include <array>", "#include <cstddef>", "#include <string_view>"], includes)
        self.assertIn("\nnamespace tembra::fixtures {\n", header)
        for name in (
            "thirdOctaveHz", "cutSectionQ12dB", "cutSectionQ24dB", "biquadCases", "eqCases", "compressorInputDb", "compressorCases",
            "distortionRampIn", "distortionCases", "reverbCases", "delayCases", "distortionPresets", "eqPresets", "compressorPresets",
            "reverbPresets", "delayPresets", "noteValues",
        ):
            self.assertIn(f"    val {name}: ", kotlin)
            self.assertIn(f"> k{name[0].upper()}{name[1:]}{{{{", header)
        for name in ("frequencyAxis", "decibelAxis", "timeAxis", "beatsAxis"):  # the plots' own: Kotlin only
            self.assertIn(f"    val {name}: ", kotlin)
        for text in (header, kotlin):
            self.assertTrue(text.endswith("\n"))
            self.assertLessEqual(max(len(line) for line in text.splitlines()), self.generator.WIDTH)
            self.assertEqual([], [line for line in text.splitlines() if line != line.rstrip()])


if __name__ == "__main__":
    unittest.main()
