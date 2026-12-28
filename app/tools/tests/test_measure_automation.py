"""Synthetic-file tests of tools/measure-automation.py (feature 015;
specs/015-automation/contracts/automation-sound-and-timing.md §7): run with
`python3 -m unittest discover -s app/tools/tests` from the repository root (or `-s tools/tests` from app/).

Every recording is written here, 16 bits at 48 000 frames a second unless a test says otherwise: half a second of
silence, as the bar played before a clip leaves, then the measurement project's sine, 440 Hz at −12 dBFS, under a
volume that the test moves, so that each file says exactly where a fade is and when a sudden change begins."""
from __future__ import annotations

import hashlib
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

TOOLS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(TOOLS))

import automation_oracle as oracle  # noqa: E402  (the path above comes first)

SCRIPT = TOOLS / "measure-automation.py"
RATE = 48000
HZ = 440.0
TONE = 10.0 ** (-12.0 / 20.0)  # the sine's peak, −12 dBFS
BEAT = 0.5                     # a beat at 120 BPM, seconds
CLIP = 4.0                     # two bars at 120 BPM in 4/4
LEAD = 0.5                     # silence before the clip
RAMP_SECONDS = 0.010           # what a sudden change is spread over
QUIET = 10.0 ** (-24.0 / 20.0)

# The measurement project's sine as `--tone` writes it: the checksum of the whole file. Another value here means the
# project's recordings are no longer of the same sound.
TONE_SHA256 = "915f376e1da4004af920bef06e6ee65745ec14379a80c93505faf510ca21893c"


def load_script():
    spec = importlib.util.spec_from_file_location("measure_automation", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module  # dataclasses resolve their annotations through sys.modules
    spec.loader.exec_module(module)
    return module


def write_wav(path: str, samples: list[float], rate: int = RATE, channels: int = 1) -> None:
    ints = [int(round(max(-1.0, min(1.0, s)) * 32767)) for s in samples]
    if channels == 2:
        ints = [value for sample in ints for value in (sample, sample)]
    with wave.open(path, "wb") as wav:
        wav.setnchannels(channels)
        wav.setsampwidth(2)
        wav.setframerate(rate)
        wav.writeframes(struct.pack(f"<{len(ints)}h", *ints))


def recording(gain, *, lead: float = LEAD, clip: float = CLIP, tail: float = 0.25, rate: int = RATE, scale: float = 1.0,
              noise: float = 0.0) -> list[float]:
    """The sine under `gain(t)`, t in seconds from the clip's first sample, between `lead` and `tail` of silence. `scale`
    is the loopback's own gain and `noise` its noise, as the deviation of a normal distribution."""
    rng = random.Random(15)
    first = round(lead * rate)
    frames = round(clip * rate)
    samples = [0.0] * (first + frames + round(tail * rate))
    for n in range(frames):
        samples[first + n] = scale * gain(n / rate) * TONE * math.sin(2.0 * math.pi * HZ * n / rate)
    if noise > 0.0:
        samples = [s + rng.gauss(0.0, noise) for s in samples]
    return samples


def fade(from_db: float, to_db: float, seconds: float = CLIP, late: float = 0.0):
    """A fade drawn as a straight line: the fader pushed evenly from one level to the other over `seconds`, begun
    `late` seconds after the clip's first sample."""
    start = oracle.travel_of(oracle.VOLUME, from_db)
    end = oracle.travel_of(oracle.VOLUME, to_db)

    def gain(t: float) -> float:
        share = min(1.0, max(0.0, (t - late) / seconds))
        return oracle.fader_gain(start + (end - start) * share)

    return gain


def sudden(at: float, to_db: float = -24.0, spread: float = RAMP_SECONDS):
    """Unity until `at` seconds, then to `to_db` in a straight line of the gain over `spread` seconds."""
    target = 10.0 ** (to_db / 20.0)

    def gain(t: float) -> float:
        if t <= at:
            return 1.0
        if spread <= 0.0 or t >= at + spread:
            return target
        return 1.0 + (target - 1.0) * (t - at) / spread

    return gain


def sweep(seconds: float = 2.0, block: int = 0):
    """Silence to +6 dB along the fader's travel in `seconds`, then held. With `block` the gain is taken once for every
    `block` frames and held between: the zipper a setting makes when it is moved block by block."""

    def gain(t: float) -> float:
        if block > 0:
            t = math.floor(t * RATE / block) * block / RATE
        return oracle.fader_gain(min(1.0, t / seconds))

    return gain


class MeasureAutomationTest(unittest.TestCase):
    def setUp(self):
        self.module = load_script()
        self.dir = tempfile.TemporaryDirectory()

    def tearDown(self):
        self.dir.cleanup()

    def path(self, name: str) -> str:
        return os.path.join(self.dir.name, name)

    def file(self, name: str, samples: list[float], rate: int = RATE, channels: int = 1) -> str:
        path = self.path(name)
        write_wav(path, samples, rate, channels)
        return path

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

    def ramp(self, path: str, *more: str) -> tuple[int, dict]:
        return self.run_main(["--ramp", path, "--from-db", "0", "--to-db", "-24", "--bars", "2", "--bpm", "120", *more])

    # --- The measurement project's sine -------------------------------------------------------------------------------

    def test_tone_is_two_bars_of_440_hz_at_minus_12_dbfs(self):
        path = self.path("tone.wav")
        code, result = self.run_main(["--tone", path])
        self.assertEqual(0, code)
        self.assertEqual("tone", result["mode"])
        with wave.open(path, "rb") as wav:
            self.assertEqual((1, 2, RATE, 4 * RATE), (wav.getnchannels(), wav.getsampwidth(), wav.getframerate(), wav.getnframes()))
            values = struct.unpack(f"<{4 * RATE}h", wav.readframes(4 * RATE))
        self.assertEqual(4 * RATE, result["frames"])
        self.assertEqual(4.0, result["seconds"])
        self.assertEqual(0, values[0])
        # Every sample is the sine's, rounded to 16 bits: 440 Hz, whose peak is −12 dBFS.
        for n in list(range(0, 600)) + list(range(4 * RATE - 600, 4 * RATE)) + list(range(0, 4 * RATE, 997)):
            self.assertEqual(round(32767 * TONE * math.sin(2.0 * math.pi * ((440 * n) % RATE) / RATE)), values[n], n)
        self.assertEqual(round(32767 * TONE), max(values))
        self.assertEqual(-round(32767 * TONE), min(values))
        # Four seconds are 1 760 whole cycles: the clip ends where it began, without a step.
        self.assertLess(abs(values[-1]), 2 * round(32767 * TONE * math.sin(2.0 * math.pi * 440 / RATE)))

    def test_tone_is_the_same_bytes_on_every_run(self):
        first, second = self.path("first.wav"), self.path("second.wav")
        _, result = self.run_main(["--tone", first])
        self.assertEqual(0, self.run_main(["--tone", second])[0])
        self.assertEqual(Path(first).read_bytes(), Path(second).read_bytes())
        digest = hashlib.sha256(Path(first).read_bytes()).hexdigest()
        self.assertEqual(digest, result["sha256"])
        self.assertEqual(TONE_SHA256, digest)

    def test_the_tools_own_tone_reads_as_a_clip_without_a_fade(self):
        tone = self.path("tone.wav")
        self.assertEqual(0, self.run_main(["--tone", tone])[0])
        with wave.open(tone, "rb") as wav:
            values = struct.unpack(f"<{4 * RATE}h", wav.readframes(4 * RATE))
        lead = [0.0] * round(LEAD * RATE)
        path = self.file("plain.wav", lead + [v / 32767 for v in values] + lead)
        code, result = self.run_main(["--ramp", path, "--from-db", "0", "--to-db", "0", "--bars", "2", "--bpm", "120"])
        self.assertEqual(0, code)
        self.assertAlmostEqual(LEAD, result["onsetS"], delta=0.0001)
        self.assertLess(result["largestDb"], 0.01)

    # --- A fade against the drawn curve ---------------------------------------------------------------------------------

    def test_ramp_reads_the_level_at_every_tenth_of_a_beat_of_a_two_bar_fade(self):
        path = self.file("fade.wav", recording(fade(0.0, -24.0)))
        code, result = self.ramp(path)
        self.assertEqual(0, code)
        self.assertEqual("ramp", result["mode"])
        self.assertAlmostEqual(LEAD, result["onsetS"], delta=0.0001)
        points = result["points"]
        self.assertEqual(81, len(points))  # eight beats, and the two ends
        self.assertEqual([round(k / 10, 1) for k in range(81)], [p["beat"] for p in points])
        start = oracle.travel_of(oracle.VOLUME, 0.0)
        end = oracle.travel_of(oracle.VOLUME, -24.0)
        for point in points[1:-1]:
            drawn = oracle.value_of(oracle.VOLUME, start + (end - start) * point["beat"] / 8.0)
            self.assertAlmostEqual(drawn, point["expectedDb"], delta=0.001)
            self.assertAlmostEqual(drawn, point["db"], delta=0.05)
            self.assertLess(abs(point["distanceDb"]), 0.05)
        # The fader's taper has a knot at −12 dB: the fade is not one straight line in dB, and the level halfway is not −12.
        self.assertAlmostEqual(-9.857, points[40]["db"], delta=0.05)
        self.assertAlmostEqual(-24.0, points[80]["db"], delta=0.05)
        self.assertLess(result["largestDb"], 0.05)
        self.assertEqual(0.5, result["within"])
        self.assertLess(abs(result["lateMs"]), 0.5)

    def test_ramp_does_not_depend_on_the_loopbacks_gain_its_noise_or_its_channels(self):
        clean = self.ramp(self.file("fade.wav", recording(fade(0.0, -24.0))))[1]
        quiet = self.ramp(self.file("quiet.wav", recording(fade(0.0, -24.0), scale=0.4, noise=10.0 ** (-80.0 / 20.0), lead=1.3)))
        stereo = self.ramp(self.file("stereo.wav", recording(fade(0.0, -24.0)), channels=2))
        for code, result in (quiet, stereo):
            self.assertEqual(0, code)
            self.assertLess(result["largestDb"], 0.1)
            for a, b in zip(clean["points"], result["points"]):
                self.assertAlmostEqual(a["db"], b["db"], delta=0.1)
            self.assertLess(abs(result["lateMs"]), 1.0)
        self.assertAlmostEqual(1.3, quiet[1]["onsetS"], delta=0.0002)

    def test_ramp_reads_a_recorder_at_another_rate(self):
        path = self.file("fade441.wav", recording(fade(0.0, -24.0), rate=44100), rate=44100)
        code, result = self.ramp(path)
        self.assertEqual(0, code)
        self.assertEqual(44100, result["rate"])
        self.assertLess(result["largestDb"], 0.05)

    def test_ramp_fails_a_fade_that_leaves_the_drawn_curve(self):
        # A fade that is even in the gain and not in the fader's throw: the same two ends, another way between them.
        def even_gain(t: float) -> float:
            return 1.0 + (QUIET - 1.0) * min(1.0, t / CLIP)

        code, result = self.ramp(self.file("gain.wav", recording(even_gain)))
        self.assertEqual(1, code)
        self.assertGreater(result["largestDb"], 3.0)
        self.assertAlmostEqual(6.3, result["largestAtBeat"], delta=0.5)  # where the two ways lie furthest apart
        # A fade that stops a decibel short of its end.
        code, result = self.ramp(self.file("short.wav", recording(fade(0.0, -23.0))))
        self.assertEqual(1, code)
        self.assertAlmostEqual(1.0, result["largestDb"], delta=0.05)
        self.assertEqual(8.0, result["largestAtBeat"])
        # The bound is --within.
        self.assertEqual(0, self.ramp(self.file("short2.wav", recording(fade(0.0, -23.0))), "--within", "1.2")[0])

    def test_ramp_fails_a_fade_that_is_late_by_5_ms(self):
        path = self.file("late.wav", recording(fade(0.0, -24.0, late=0.005)))
        code, result = self.ramp(path, "--late-within", "2")
        self.assertEqual(1, code)
        # 5 ms of a fade this slow are a twentieth of a decibel: the level alone would pass, the fade's place does not.
        self.assertLess(result["largestDb"], 0.1)
        self.assertAlmostEqual(5.0, result["lateMs"], delta=0.5)
        self.assertEqual(2.0, result["lateWithin"])
        self.assertFalse(result["ok"])
        early = self.ramp(self.file("early.wav", recording(fade(0.0, -24.0, late=-0.005))), "--late-within", "2")
        self.assertEqual(1, early[0])
        self.assertAlmostEqual(-5.0, early[1]["lateMs"], delta=0.5)
        # A millisecond is inside that bound, and a wider bound takes the 5 ms.
        code, result = self.ramp(self.file("late1.wav", recording(fade(0.0, -24.0, late=0.001))), "--late-within", "2")
        self.assertEqual(0, code)
        self.assertAlmostEqual(1.0, result["lateMs"], delta=0.2)
        self.assertEqual(0, self.ramp(path, "--late-within", "8")[0])

    def test_ramp_says_how_late_a_fade_is_and_holds_it_only_when_asked(self):
        # The level is the bound of SC-003, and a real recording's noise and gain move the fade's place by milliseconds:
        # without --late-within the figure is printed and the verdict is the level's.
        path = self.file("late.wav", recording(fade(0.0, -24.0, late=0.005)))
        code, result = self.ramp(path)
        self.assertEqual(0, code)
        self.assertAlmostEqual(5.0, result["lateMs"], delta=0.5)
        self.assertIsNone(result["lateWithin"])
        self.assertTrue(result["ok"])
        code, text = self.run_text(["--ramp", path, "--from-db", "0", "--to-db", "-24", "--bars", "2", "--bpm", "120"])
        self.assertEqual(0, code)
        self.assertIn("ms late (not held", text)
        code, text = self.run_text(["--ramp", path, "--from-db", "0", "--to-db", "-24", "--bars", "2", "--bpm", "120", "--late-within", "2"])
        self.assertEqual(1, code)
        self.assertIn("ms late (bound 2 ms)", text)
        self.assertIn("beyond the bound", text)

    def test_ramp_of_one_straight_line_in_db_has_no_place_to_read(self):
        # From 0 to −12 dB the taper is one line: a fade that is late and one that is quieter look the same.
        path = self.file("line.wav", recording(fade(0.0, -12.0)))
        code, result = self.run_main(["--ramp", path, "--from-db", "0", "--to-db", "-12", "--bars", "2", "--bpm", "120"])
        self.assertEqual(0, code)
        self.assertLess(result["largestDb"], 0.05)
        self.assertIsNone(result["lateMs"])

    def test_ramp_up_from_silence_holds_the_points_that_sound(self):
        path = self.file("up.wav", recording(fade(-math.inf, 6.0), scale=0.5))
        code, result = self.run_main(["--ramp", path, "--from-db=-inf", "--to-db", "6", "--bars", "2", "--bpm", "120"])
        self.assertEqual(0, code)
        self.assertIsNone(result["points"][0]["expectedDb"])  # silence: nothing to hold
        self.assertIsNone(result["points"][0]["distanceDb"])
        self.assertAlmostEqual(6.0, result["points"][80]["db"], delta=0.05)
        self.assertAlmostEqual(0.0, result["points"][56]["db"], delta=0.05)  # travel 0.7 of the throw
        self.assertLess(result["largestDb"], 0.1)

    # --- A sudden change against the beat ---------------------------------------------------------------------------------

    def step(self, path: str, *more: str) -> tuple[int, dict]:
        return self.run_main(["--step", path, "--bpm", "120", *more])

    def test_step_finds_a_sudden_change_a_beat_after_the_clips_first_sample(self):
        path = self.file("step.wav", recording(sudden(BEAT)))
        code, result = self.step(path)
        self.assertEqual(0, code)
        self.assertEqual("step", result["mode"])
        self.assertAlmostEqual(LEAD, result["onsetS"], delta=0.0001)
        self.assertAlmostEqual(LEAD + BEAT, result["changeS"], delta=0.0002)
        self.assertEqual(500.0, result["beatMs"])
        self.assertAlmostEqual(500.0, result["intervalMs"], delta=0.2)
        self.assertLess(abs(result["errorMs"]), 0.2)
        self.assertAlmostEqual(10.0, result["lengthMs"], delta=0.5)
        self.assertAlmostEqual(-24.0, result["changeDb"], delta=0.1)
        self.assertEqual(1.0, result["within"])
        self.assertTrue(result["ok"])

    def test_step_passes_within_1_ms_and_fails_2_ms(self):
        code, result = self.step(self.file("late09.wav", recording(sudden(BEAT + 0.0009))))
        self.assertEqual(0, code)
        self.assertAlmostEqual(0.9, result["errorMs"], delta=0.1)
        code, result = self.step(self.file("late2.wav", recording(sudden(BEAT + 0.002))))
        self.assertEqual(1, code)
        self.assertAlmostEqual(2.0, result["errorMs"], delta=0.1)
        self.assertFalse(result["ok"])
        code, result = self.step(self.file("early2.wav", recording(sudden(BEAT - 0.002))))
        self.assertEqual(1, code)
        self.assertAlmostEqual(-2.0, result["errorMs"], delta=0.1)
        # The bound is --within, in milliseconds.
        self.assertEqual(0, self.step(self.path("late2.wav"), "--within", "2.5")[0])
        self.assertEqual(1, self.step(self.path("late09.wav"), "--within", "0.5")[0])

    def test_step_does_not_depend_on_the_recordings_latency_its_gain_or_its_noise(self):
        # Both events are in the one recording: where it begins, how loud it is and what it adds do not enter.
        for name, more in (("far.wav", {"lead": 1.37}), ("quiet.wav", {"scale": 0.3}), ("noisy.wav", {"noise": 10.0 ** (-70.0 / 20.0)})):
            code, result = self.step(self.file(name, recording(sudden(BEAT), **more)))
            self.assertEqual(0, code, name)
            self.assertLess(abs(result["errorMs"]), 0.3, name)
        code, result = self.step(self.file("step441.wav", recording(sudden(BEAT), rate=44100), rate=44100, channels=2))
        self.assertEqual(0, code)
        self.assertLess(abs(result["errorMs"]), 0.3)

    def test_step_reads_a_change_upwards_and_another_tempo(self):
        def up(t: float) -> float:
            return QUIET + (1.0 - QUIET) * min(1.0, max(0.0, (t - 60.0 / 90.0) / RAMP_SECONDS))

        code, result = self.run_main(["--step", self.file("up.wav", recording(up)), "--bpm", "90"])
        self.assertEqual(0, code)
        self.assertAlmostEqual(666.667, result["beatMs"], delta=0.001)
        self.assertLess(abs(result["errorMs"]), 0.2)
        self.assertAlmostEqual(24.0, result["changeDb"], delta=0.1)
        # Held to the wrong tempo the same change is a sixth of a second from its beat.
        self.assertEqual(1, self.step(self.path("up.wav"))[0])

    def test_step_reads_a_change_made_in_one_sample_half_a_millisecond_early_at_most(self):
        # The level is followed over half a period of the tone, 1.1 ms: a change that takes no time is read as that long
        # and as begun half of it earlier. From 2 ms on a change is read where it is.
        for name, more in (("down.wav", {}), ("slight.wav", {"to_db": -3.0})):
            code, result = self.step(self.file(name, recording(sudden(BEAT, spread=0.0, **more))))
            self.assertEqual(0, code, name)
            self.assertLessEqual(result["errorMs"], 0.0, name)
            self.assertGreater(result["errorMs"], -0.65, name)
            self.assertAlmostEqual(1.15, result["lengthMs"], delta=0.15, msg=name)
        code, result = self.step(self.file("short.wav", recording(sudden(BEAT, spread=0.002))))
        self.assertEqual(0, code)
        self.assertLess(abs(result["errorMs"]), 0.05)
        self.assertAlmostEqual(2.0, result["lengthMs"], delta=0.15)

    def test_step_without_a_change_is_not_a_measurement(self):
        code, result = self.step(self.file("flat.wav", recording(lambda t: 1.0)))
        self.assertEqual(2, code)
        self.assertIn("error", result)

    # --- Zipper noise ---------------------------------------------------------------------------------------------------

    def test_zipper_tells_a_stepped_sweep_from_a_smooth_one(self):
        smooth = self.file("smooth.wav", recording(sweep()))
        code, result = self.run_main(["--zipper", smooth, "--hz", "440"])
        self.assertEqual(0, code)
        self.assertEqual("zipper", result["mode"])
        self.assertAlmostEqual(2.0 * TONE, result["peak"], delta=0.002)  # +6 dB at the top of the throw
        self.assertAlmostEqual(result["peak"] / (RAMP_SECONDS * RATE), result["rampStep"], delta=1e-6)
        self.assertLess(result["levelStep"], 0.5 * result["rampStep"])
        self.assertTrue(result["ok"])
        # The same sweep taken once a block of 256 frames: every block's first sample is a step in the level.
        stepped = self.file("stepped.wav", recording(sweep(block=256)))
        code, result = self.run_main(["--zipper", stepped, "--hz", "440"])
        self.assertEqual(1, code)
        self.assertGreater(result["levelStep"], 2.0 * result["rampStep"])
        self.assertGreater(result["overRamp"], 2.0)
        self.assertGreater(result["levelStepAtS"], LEAD)
        self.assertLess(result["levelStepAtS"], LEAD + 2.0)
        self.assertFalse(result["ok"])

    def test_zipper_passes_a_sweep_made_by_hand(self):
        # A hand's sweep: the fader's value taken sixty times a second and reached each time by the strip's 10 ms ramp.
        frames = round(CLIP * RATE)
        gains = []
        current = 0.0
        step = 0.0
        left = 0
        for n in range(frames):
            if n % 800 == 0:
                target = oracle.fader_gain(min(1.0, n / RATE / 2.0))
                step = (target - current) / 480
                left = 480
            if left > 0:
                current += step
                left -= 1
            gains.append(current)
        path = self.file("hand.wav", recording(lambda t: gains[min(frames - 1, round(t * RATE))]))
        code, result = self.run_main(["--zipper", path, "--hz", "440"])
        self.assertEqual(0, code)
        self.assertLess(result["overRamp"], 1.0)

    def test_zipper_finds_one_click_under_noise_and_says_where(self):
        def click(t: float) -> float:
            return 1.0 if t < 1.2345 else 0.98

        noise = 10.0 ** (-80.0 / 20.0)
        steady = self.file("steady.wav", recording(lambda t: 1.0, noise=noise))
        code, result = self.run_main(["--zipper", steady, "--hz", "440"])
        self.assertEqual(0, code)
        self.assertGreater(result["noiseStep"], 0.0)
        self.assertAlmostEqual(result["noiseStep"] / result["rampStep"], result["noiseOverRamp"], delta=0.01)
        self.assertLess(result["levelStep"], result["noiseStep"])  # the noise's own, and allowed as that
        clicked = self.file("click.wav", recording(click, noise=noise))
        code, result = self.run_main(["--zipper", clicked, "--hz", "440"])
        self.assertEqual(1, code)
        self.assertAlmostEqual(LEAD + 1.2345, result["levelStepAtS"], delta=0.001)
        # The largest sample step, as feature 012's sweep check gives it, is the sine's own and says nothing here.
        self.assertLess(result["largestStep"], result["allowedStep"])
        self.assertTrue(result["largestStepAllowed"])
        # The bound is --within, in steps of the 10 ms ramp.
        self.assertEqual(0, self.run_main(["--zipper", clicked, "--hz", "440", "--within", "200"])[0])

    def test_zipper_does_not_fail_a_steady_tone_for_the_recordings_noise(self):
        # Noise at −70 dBFS takes the largest step between two samples over the bound of feature 012's sweep check with no
        # move in the level at all: that figure is printed, and the verdict is the level's.
        path = self.file("noisy.wav", recording(lambda t: 1.0, noise=10.0 ** (-70.0 / 20.0)))
        code, result = self.run_main(["--zipper", path, "--hz", "440"])
        self.assertEqual(0, code)
        self.assertFalse(result["largestStepAllowed"])
        self.assertGreater(result["largestStep"], result["allowedStep"])
        self.assertLessEqual(result["levelStep"], result["allowedLevelStep"])
        self.assertGreater(result["noiseOverRamp"], 1.0)  # and it says how coarse the reading is under that noise
        self.assertTrue(result["ok"])

    # --- The forms, the outputs and the exit statuses -------------------------------------------------------------------------

    def test_text_output_says_the_figures_and_the_verdict(self):
        code, text = self.run_text(["--ramp", self.file("fade.wav", recording(fade(0.0, -24.0))), "--from-db", "0", "--to-db", "-24", "--bars", "2",
                                    "--bpm", "120"])
        self.assertEqual(0, code)
        self.assertIn("largest distance", text)
        self.assertIn("OK", text)
        code, text = self.run_text(["--step", self.file("late2.wav", recording(sudden(BEAT + 0.002))), "--bpm", "120"])
        self.assertEqual(1, code)
        self.assertIn("beyond the bound", text)
        code, text = self.run_text(["--zipper", self.file("stepped.wav", recording(sweep(block=256))), "--hz", "440"])
        self.assertEqual(1, code)
        self.assertIn("beyond the bound", text)
        code, text = self.run_text(["--tone", self.path("tone.wav")])
        self.assertEqual(0, code)
        self.assertIn("sha256", text)

    def test_what_cannot_be_read_is_exit_status_2(self):
        fade_file = self.file("fade.wav", recording(fade(0.0, -24.0)))
        cases = [
            ["--ramp", self.path("missing.wav"), "--from-db", "0", "--to-db", "-24", "--bars", "2", "--bpm", "120"],
            ["--ramp", fade_file, "--from-db", "0", "--to-db", "-24", "--bars", "2"],            # no tempo
            ["--ramp", fade_file, "--to-db", "-24", "--bars", "2", "--bpm", "120"],               # no first level
            ["--ramp", fade_file, "--from-db", "0", "--to-db", "-24", "--bars", "4", "--bpm", "120"],  # the recording ends first
            ["--step", fade_file],                                                               # no tempo
            ["--step", self.file("silence.wav", [0.0] * RATE), "--bpm", "120"],                  # no clip
            ["--zipper", self.file("silence2.wav", [0.0] * RATE), "--hz", "440"],                # no tone
            ["--ramp", fade_file, "--step", fade_file, "--bpm", "120"],                          # two forms at once
            [],                                                                                  # none
        ]
        for args in cases:
            code, result = self.run_main(args)
            self.assertEqual(2, code, args)
            self.assertIn("error", result, args)
        # A recording that begins inside the clip has no first sample to measure from.
        inside = self.file("inside.wav", recording(sudden(BEAT), lead=0.0))
        self.assertEqual(2, self.run_main(["--step", inside, "--bpm", "120"])[0])


if __name__ == "__main__":
    unittest.main()
