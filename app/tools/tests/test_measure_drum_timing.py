"""Synthetic-file tests of tools/measure-drum-timing.py (feature 014, T133): run with
`python3 -m unittest discover -s app/tools/tests` from the repository root (or `-s tools/tests` from app/).

Every recording is written here at 48 000 frames a second: a kick is a 60 Hz burst that decays, a click a 3 kHz one of
5 ms, a tap a short burst of noise, so each file says exactly when each hit begins."""
from __future__ import annotations

import importlib.util
import io
import json
import math
import os
import random
import struct
import sys
import tempfile
import unittest
import wave
from contextlib import redirect_stdout
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "measure-drum-timing.py"
RATE = 48000


def load_script():
    spec = importlib.util.spec_from_file_location("measure_drum_timing", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module  # dataclasses resolve their annotations through sys.modules
    spec.loader.exec_module(module)
    return module


def write_mono(path: str, samples: list[float]) -> None:
    frames = struct.pack(f"<{len(samples)}h", *(int(max(-1.0, min(1.0, s)) * 32767) for s in samples))
    with wave.open(path, "wb") as wav:
        wav.setnchannels(1)
        wav.setsampwidth(2)
        wav.setframerate(RATE)
        wav.writeframes(frames)


def add_kick(buffer: list[float], at_seconds: float, amplitude: float = 0.9) -> None:
    start = round(at_seconds * RATE)
    for i in range(int(0.08 * RATE)):
        if start + i < len(buffer):
            t = i / RATE
            buffer[start + i] += amplitude * math.exp(-t / 0.02) * math.sin(2 * math.pi * 60.0 * t + math.pi / 2)


def add_click(buffer: list[float], at_seconds: float, amplitude: float = 0.6) -> None:
    start = round(at_seconds * RATE)
    for i in range(int(0.005 * RATE)):
        if start + i < len(buffer):
            t = i / RATE
            buffer[start + i] += amplitude * math.sin(2 * math.pi * 3000.0 * t + math.pi / 2) * (1 - i / (0.005 * RATE))


def add_burst(buffer: list[float], at_seconds: float, amplitude: float, millis: float, rng: random.Random) -> None:
    start = round(at_seconds * RATE)
    for i in range(int(millis / 1000 * RATE)):
        if start + i < len(buffer):
            buffer[start + i] += amplitude * (1 if rng.random() < 0.5 else -1)


def beat_seconds(bpm: float) -> float:
    return 60.0 / bpm


class MeasureDrumTimingTest(unittest.TestCase):
    def setUp(self):
        self.module = load_script()
        self.dir = tempfile.TemporaryDirectory()

    def tearDown(self):
        self.dir.cleanup()

    def path(self, name: str) -> str:
        return os.path.join(self.dir.name, name)

    def run_main(self, args: list[str]) -> tuple[int, dict]:
        out = io.StringIO()
        with redirect_stdout(out):
            code = self.module.main(args + ["--json"])
        return code, json.loads(out.getvalue())

    def run_text(self, args: list[str]) -> tuple[int, str]:
        out = io.StringIO()
        with redirect_stdout(out):
            code = self.module.main(args)
        return code, out.getvalue()

    # --- A pattern against its grid -----------------------------------------------------------------------------------

    def pattern_file(self, name: str, steps: str, bpm: float, passes: int, *, lead: float = 0.5, swing: float = 0.0,
                     clock: float = 1.0, shift: dict[int, float] | None = None, drop: set[int] | None = None,
                     extra: list[float] | None = None, tail: float = 0.5) -> str:
        """[passes] passes of a one-bar 4/4 pattern; hit k of the file is moved by shift[k] ms or left out (drop)."""
        step = beat_seconds(bpm) / 4
        length = len(steps) * step
        buffer = [0.0] * int((lead + passes * length + tail) * clock * RATE)
        k = 0
        for p in range(passes):
            for s, symbol in enumerate(steps):
                if symbol == ".":
                    continue
                at = p * length + s * step + (swing / 100 * step / 3 if s % 2 == 1 else 0.0)
                if not (drop and k in drop):
                    add_kick(buffer, lead + (at + (shift or {}).get(k, 0.0) / 1000) * clock)
                k += 1
        for at in extra or []:
            add_kick(buffer, lead + at * clock)
        path = self.path(name)
        write_mono(path, buffer)
        return path

    def test_hits_on_their_places_are_found_and_within_the_bound(self):
        steps = "x...x...x...x..."
        path = self.pattern_file("even.wav", steps, 120.0, passes=4)
        code, result = self.run_main([path, "--bpm", "120", "--signature", "4/4", "--steps", steps, "--within", "1.0"])
        self.assertEqual(0, code)
        self.assertEqual(16, result["expected"])
        self.assertEqual(16, result["found"])
        self.assertEqual(0, result["missing"])
        self.assertEqual(0, result["extra"])
        self.assertEqual(4, result["passes"])
        self.assertLess(result["maxResidualMs"], 0.1)
        self.assertLess(abs(result["clockPpm"]), 5.0)
        self.assertLess(abs(result["firstLastMs"]), 0.1)
        self.assertTrue(result["ok"])
        self.assertEqual([0, 4, 8, 12], [row["step"] for row in result["perStep"]])

    def test_the_recorders_clock_is_fitted_as_a_straight_line(self):
        # A recorder 100 ppm fast stretches every interval: the fit takes it, the residuals stay at zero.
        steps = "x.x.x.x.x.x.x.x."
        path = self.pattern_file("fast.wav", steps, 120.0, passes=8, clock=1.0001)
        code, result = self.run_main([path, "--bpm", "120", "--signature", "4/4", "--steps", steps])
        self.assertEqual(0, code)
        self.assertAlmostEqual(100.0, result["clockPpm"], delta=5.0)
        self.assertLess(result["maxResidualMs"], 0.1)

    def test_a_hit_off_its_place_is_the_largest_residual_and_fails_the_bound(self):
        steps = "x...x...x...x..."
        path = self.pattern_file("late.wav", steps, 120.0, passes=4, shift={9: 2.0})
        code, result = self.run_main([path, "--bpm", "120", "--signature", "4/4", "--steps", steps, "--within", "1.0"])
        self.assertEqual(1, code)
        self.assertFalse(result["ok"])
        self.assertAlmostEqual(2.0, result["maxResidualMs"], delta=0.2)

    def test_missing_and_extra_hits_are_counted(self):
        steps = "x...x...x...x..."
        # A hit left out of the second pass, one between two steps of the third.
        path = self.pattern_file("gaps.wav", steps, 120.0, passes=4, drop={5}, extra=[2 * 2.0 + 0.25])
        code, result = self.run_main([path, "--bpm", "120", "--signature", "4/4", "--steps", steps])
        self.assertEqual(1, code)
        self.assertEqual(1, result["missing"])
        self.assertEqual(1, result["extra"])
        self.assertEqual(15, result["found"])

    def test_the_first_pass_is_held_against_the_last(self):
        steps = "x...x...x...x..."
        # Every hit of the last pass 1.5 ms late: against the nominal grid that is the whole of it; the fitted clock,
        # a straight line through every pass, takes part of it, so the fitted difference is smaller but still there.
        path = self.pattern_file("drift.wav", steps, 120.0, passes=6, shift={k: 1.5 for k in range(20, 24)})
        code, result = self.run_main([path, "--bpm", "120", "--signature", "4/4", "--steps", steps, "--within", "2.0"])
        self.assertEqual(6, result["passes"])
        self.assertAlmostEqual(1.5, result["firstLastRawMs"], delta=0.2)
        self.assertGreater(result["firstLastMs"], 0.2)

    def test_swing_moves_every_second_step(self):
        steps = "xxxxxxxxxxxxxxxx"
        path = self.pattern_file("swing.wav", steps, 120.0, passes=2, swing=50.0)
        code, swung = self.run_main([path, "--bpm", "120", "--signature", "4/4", "--steps", steps, "--swing", "50"])
        self.assertEqual(0, code)
        self.assertLess(swung["maxResidualMs"], 0.1)
        # Read as straight, the second step is 20.8 ms late (a step of 125 ms, a third of it at 50 %).
        code, straight = self.run_main([path, "--bpm", "120", "--signature", "4/4", "--steps", steps, "--within", "30"])
        second = next(row for row in straight["perStep"] if row["step"] == 1)
        self.assertGreater(abs(second["meanMs"]), 5.0)

    def test_a_file_that_cannot_be_read_or_a_pattern_that_is_not_there_exits_two(self):
        missing = self.path("absent.wav")
        code, _ = self.run_text([missing, "--bpm", "120", "--signature", "4/4", "--steps", "x...x...x...x..."])
        self.assertEqual(2, code)
        silent = self.path("silent.wav")
        write_mono(silent, [0.0] * RATE)
        code, _ = self.run_text([silent, "--bpm", "120", "--signature", "4/4", "--steps", "x...x...x...x..."])
        self.assertEqual(2, code)

    def test_a_steps_string_that_does_not_fill_the_bars_exits_two(self):
        path = self.pattern_file("even.wav", "x...x...x...x...", 120.0, passes=2)
        code, _ = self.run_text([path, "--bpm", "120", "--signature", "4/4", "--steps", "x...x..."])
        self.assertEqual(2, code)

    # --- The kick against the click -------------------------------------------------------------------------------------

    def click_file(self, name: str, passes: int, late_last_ms: float) -> str:
        """A kick and a click on every beat of 4/4 at 120 BPM; the kicks of the last pass come [late_last_ms] late."""
        beat = beat_seconds(120.0)
        lead = 0.5
        buffer = [0.0] * int((lead + passes * 4 * beat + 0.5) * RATE)
        for p in range(passes):
            for b in range(4):
                at = lead + (p * 4 + b) * beat
                add_click(buffer, at)
                add_kick(buffer, at + (late_last_ms / 1000 if p == passes - 1 else 0.0))
        path = self.path(name)
        write_mono(path, buffer)
        return path

    def test_with_click_the_kick_and_the_click_are_told_apart_and_held_together(self):
        path = self.click_file("together.wav", passes=4, late_last_ms=0.0)
        code, result = self.run_main([path, "--bpm", "120", "--signature", "4/4", "--steps", "x...x...x...x...", "--with-click"])
        self.assertEqual(0, code)
        click = result["click"]
        self.assertEqual(16, click["kicks"])
        self.assertEqual(16, click["clicks"])
        self.assertEqual(16, click["paired"])
        self.assertLess(abs(click["lastPassLaterMs"]), 0.2)
        self.assertTrue(result["ok"])

    def test_with_click_a_last_pass_later_against_the_click_fails(self):
        path = self.click_file("later.wav", passes=4, late_last_ms=2.0)
        code, result = self.run_main([path, "--bpm", "120", "--signature", "4/4", "--steps", "x...x...x...x...", "--with-click", "--within", "1.0"])
        self.assertEqual(1, code)
        self.assertAlmostEqual(2.0, result["click"]["lastPassLaterMs"], delta=0.3)

    # --- A steady tone under the repeat ---------------------------------------------------------------------------------

    def tone_file(self, name: str, dip_ms: float) -> str:
        """A 440 Hz tone with a kick on every beat of one 4/4 bar; [dip_ms] of silence in the tone at 1 s, between two."""
        buffer = [0.15 * math.sin(2 * math.pi * 440.0 * i / RATE) for i in range(int(2.5 * RATE))]
        start = int(1.0 * RATE)
        for i in range(start, start + int(dip_ms / 1000 * RATE)):
            buffer[i] = 0.0
        for b in range(4):
            add_kick(buffer, 0.25 + b * 0.5)
        path = self.path(name)
        write_mono(path, buffer)
        return path

    def test_tone_finds_a_twelve_millisecond_dip(self):
        path = self.tone_file("dip.wav", dip_ms=12.0)
        code, result = self.run_main([path, "--bpm", "120", "--signature", "4/4", "--steps", "x...x...x...x...", "--tone", "440"])
        self.assertEqual(1, code)
        tone = result["tone"]
        self.assertEqual(1, len(tone["dips"]))
        self.assertAlmostEqual(12.0, tone["dips"][0]["ms"], delta=2.0)
        self.assertAlmostEqual(1000.0, tone["dips"][0]["atMs"], delta=3.0)

    def test_tone_passes_a_clean_file(self):
        path = self.tone_file("clean.wav", dip_ms=0.0)
        code, result = self.run_main([path, "--bpm", "120", "--signature", "4/4", "--steps", "x...x...x...x...", "--tone", "440"])
        self.assertEqual(0, code)
        self.assertEqual([], result["tone"]["dips"])

    # --- Two platforms step by step -------------------------------------------------------------------------------------

    def test_compare_holds_two_results_within_and_beyond_a_millisecond(self):
        steps = "x...x...x...x..."
        a = self.pattern_file("a.wav", steps, 120.0, passes=4)
        b = self.pattern_file("b.wav", steps, 120.0, passes=4, shift={1: 0.5, 5: 0.5, 9: 0.5, 13: 0.5})
        c = self.pattern_file("c.wav", steps, 120.0, passes=4, shift={2: 1.8, 6: 1.8, 10: 1.8, 14: 1.8})
        results = {}
        for name, path in (("a", a), ("b", b), ("c", c)):
            _, result = self.run_main([path, "--bpm", "120", "--signature", "4/4", "--steps", steps, "--within", "5"])
            results[name] = self.path(f"{name}.json")
            Path(results[name]).write_text(json.dumps(result))
        code, within = self.run_main(["--compare", results["a"], results["b"], "--within", "1.0"])
        self.assertEqual(0, code)
        self.assertLess(within["largestMs"], 1.0)
        code, beyond = self.run_main(["--compare", results["a"], results["c"], "--within", "1.0"])
        self.assertEqual(1, code)
        self.assertAlmostEqual(1.8, beyond["largestMs"], delta=0.3)
        worst = max(beyond["perStep"], key=lambda row: row["differenceMs"])
        self.assertEqual(8, worst["step"])

    # --- Taps at the screen ---------------------------------------------------------------------------------------------

    def taps_file(self, name: str, intervals_ms: list[float]) -> str:
        rng = random.Random(14)
        gap = 0.45
        buffer = [0.0] * int((0.3 + len(intervals_ms) * gap + 0.5) * RATE)
        for index, interval in enumerate(intervals_ms):
            tap = 0.3 + index * gap
            add_burst(buffer, tap, 0.35, 3.0, rng)
            add_kick(buffer, tap + interval / 1000)
        path = self.path(name)
        write_mono(path, buffer)
        return path

    def test_taps_pairs_a_hundred_taps_with_their_sounds(self):
        rng = random.Random(6)
        intervals = [40 + rng.random() * 30 for _ in range(96)] + [95.0, 110.0, 120.0, 150.0]
        path = self.taps_file("taps.wav", intervals)
        code, result = self.run_main(["--taps", path, "--within", "80"])
        self.assertEqual(0, code)
        self.assertEqual(100, result["pairs"])
        self.assertEqual(96, result["withinCount"])
        self.assertAlmostEqual(max(intervals), result["maxMs"], delta=1.0)

    def test_taps_fail_when_fewer_than_ninety_five_lie_within(self):
        intervals = [50.0] * 90 + [120.0] * 10
        path = self.taps_file("slow.wav", intervals)
        code, result = self.run_main(["--taps", path, "--within", "80"])
        self.assertEqual(1, code)
        self.assertEqual(90, result["withinCount"])


if __name__ == "__main__":
    unittest.main()
