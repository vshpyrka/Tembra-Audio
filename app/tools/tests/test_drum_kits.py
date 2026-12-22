"""Tests of the four bundled drum kits (feature 014, T022): the 32 committed files and tools/kits/manifest.json against
specs/014-drum-sequencer/contracts/drum-sounds-and-timing.md §1 (the files) and §2 (origin and the manifest). Run with
`python3 -m unittest discover -s app/tools/tests` from the repository root (or `-s tools/tests` from app/).

Standard library only. It reads what is committed and never runs tools/make-drum-kits.py, which needs numpy: this is
the second pair of eyes on that tool's output, and the check CI runs."""
from __future__ import annotations

import hashlib
import json
import math
import re
import struct
import unittest
import wave
from pathlib import Path

APP = Path(__file__).resolve().parents[2]
KITS_PATH = "shared/ui/src/commonMain/composeResources/files/kits"  # relative to app/, as the manifest writes it
KITS_DIR = APP / KITS_PATH
MANIFEST = APP / "tools" / "kits" / "manifest.json"
LICENCES = APP / "THIRD_PARTY_LICENSES.md"

KITS = ("studio", "vintage", "electro", "lofi")
SOUNDS = ("kick", "snare", "clap", "closedHat", "openHat", "lowTom", "highTom", "crash")  # the wire names
ALL = [(kit, sound) for kit in KITS for sound in SOUNDS]

RATE = 48000
FULL_SCALE = 32768.0
ONSET_DB = -40.0  # the first sample above this level...
ONSET_WITHIN = 48  # ...lies within the first 48 samples (1 ms)
FADE_FRAMES = 240  # the last 5 ms
DC_DB = -60.0
PEAK_DB = (-6.0, -1.0)
MAX_SECONDS = {
    "kick": 0.6,
    "snare": 0.5,
    "clap": 0.5,
    "closedHat": 0.2,
    "openHat": 0.8,
    "lowTom": 0.7,
    "highTom": 0.7,
    "crash": 1.8,
}
HEADER_BYTES = 44  # RIFF, one 16-byte fmt chunk, the data chunk's header: nothing else is written
KIT_SECONDS = 5.8
KIT_BYTES = 557152  # 5.8 s of 16-bit mono at 48 kHz and eight headers: the contract's "557 kB a kit"
BUDGET_BYTES = 2600000  # "at most 2.6 MB on disk"

# The reference bar: 4/4 at 120 BPM, a step is a sixteenth (125 ms); every hit at the Normal level (−4 dB).
BAR_FRAMES = 96000
STEP_FRAMES = 6000
NORMAL_GAIN = 10.0 ** (-4.0 / 20.0)
REFERENCE_BAR = {
    "kick": (0, 8),  # beats 1 and 3
    "snare": (4, 12),  # beats 2 and 4
    "closedHat": (0, 2, 4, 6, 8, 10, 12, 14),  # every second step
}
LOUDNESS_SPREAD_DB = 3.0
HATS_ALIKE_FRAMES = 96  # 2 ms
HATS_ALIKE = 0.98

ORIGIN_AND_LICENCE = {  # contract §2, the table
    "studio": ("recorded", "CC0-1.0"),
    "vintage": ("synthesised", "own work"),
    "electro": ("synthesised", "own work"),
    "lofi": ("derived", "own work"),  # "own work on CC0 material": the material is its pinned source
}
HEX_40 = re.compile(r"^[0-9a-f]{40}$")
HEX_64 = re.compile(r"^[0-9a-f]{64}$")


def db(ratio: float) -> float:
    return 20.0 * math.log10(ratio) if ratio > 0.0 else -math.inf


def wav_path(kit: str, sound: str) -> Path:
    return KITS_DIR / kit / (sound + ".wav")


def read_samples(path: Path) -> list[int]:
    """The samples of a canonical 16-bit mono file, as integers."""
    data = path.read_bytes()[HEADER_BYTES:]
    return list(struct.unpack("<%dh" % (len(data) // 2), data[: len(data) // 2 * 2]))


def reference_bar_rms_db(kit: dict[str, list[int]]) -> float:
    """The RMS level in dBFS of one reference bar mixed from a kit's kick, snare and closed hat."""
    bar = [0.0] * BAR_FRAMES
    for sound, steps in REFERENCE_BAR.items():
        scaled = [sample * NORMAL_GAIN / FULL_SCALE for sample in kit[sound]]
        for step in steps:
            start = step * STEP_FRAMES
            for offset, value in enumerate(scaled[: BAR_FRAMES - start]):
                bar[start + offset] += value
    return db(math.sqrt(sum(value * value for value in bar) / BAR_FRAMES))


def likeness(one: list[int], other: list[int], frames: int) -> float:
    """The correlation of two sounds' first `frames` samples: 1 when one is the other at another level."""
    a, b = one[:frames], other[:frames]
    return sum(x * y for x, y in zip(a, b)) / math.sqrt(sum(x * x for x in a) * sum(y * y for y in b))


class DrumKitFilesTest(unittest.TestCase):
    """Contract §1: every row, on the committed files."""

    _samples: dict[tuple[str, str], list[int]] = {}

    def samples(self, kit: str, sound: str) -> list[int]:
        key = (kit, sound)
        if key not in DrumKitFilesTest._samples:
            path = wav_path(kit, sound)
            self.assertTrue(path.is_file(), "missing: %s" % path)
            DrumKitFilesTest._samples[key] = read_samples(path)
        return DrumKitFilesTest._samples[key]

    def test_the_four_kits_hold_the_eight_sounds_and_nothing_else(self):
        self.assertTrue(KITS_DIR.is_dir(), "missing: %s" % KITS_DIR)
        visible = sorted(entry.name for entry in KITS_DIR.iterdir() if not entry.name.startswith("."))
        self.assertEqual(sorted(KITS), visible)
        for kit in KITS:
            files = sorted(entry.name for entry in (KITS_DIR / kit).iterdir() if not entry.name.startswith("."))
            self.assertEqual(sorted(sound + ".wav" for sound in SOUNDS), files, kit)

    def test_every_file_is_pcm_wav_at_48_khz_mono_16_bit(self):
        for kit, sound in ALL:
            with self.subTest(kit=kit, sound=sound):
                path = wav_path(kit, sound)
                self.assertTrue(path.is_file(), "missing: %s" % path)
                data = path.read_bytes()
                self.assertEqual((b"RIFF", b"WAVE", b"fmt "), (data[0:4], data[8:12], data[12:16]))
                fmt_bytes, tag, channels, rate, byte_rate, block, bits = struct.unpack("<IHHIIHH", data[16:36])
                self.assertEqual((16, 1), (fmt_bytes, tag), "a plain PCM fmt chunk")
                self.assertEqual((1, RATE, 16), (channels, rate, bits))
                self.assertEqual((RATE * 2, 2), (byte_rate, block))
                self.assertEqual(b"data", data[36:40])
                (data_bytes,) = struct.unpack("<I", data[40:44])
                self.assertEqual(len(data) - HEADER_BYTES, data_bytes, "the samples end the file: no other chunk")
                self.assertEqual(len(data) - 8, struct.unpack("<I", data[4:8])[0])
                self.assertEqual(0, data_bytes % 2)
                with wave.open(str(path), "rb") as wav:  # and the standard library reads it the same way
                    self.assertEqual((1, 2, RATE, "NONE"), (wav.getnchannels(), wav.getsampwidth(), wav.getframerate(), wav.getcomptype()))
                    self.assertEqual(data_bytes // 2, wav.getnframes())

    def test_the_onset_lies_within_the_first_48_samples(self):
        threshold = FULL_SCALE * 10.0 ** (ONSET_DB / 20.0)
        for kit, sound in ALL:
            with self.subTest(kit=kit, sound=sound):
                samples = self.samples(kit, sound)
                onset = next((index for index, sample in enumerate(samples) if abs(sample) > threshold), None)
                self.assertIsNotNone(onset, "no sample above %.0f dBFS" % ONSET_DB)
                self.assertLess(onset, ONSET_WITHIN, "the first sample above %.0f dBFS" % ONSET_DB)

    def test_the_last_5_ms_fade_to_digital_silence(self):
        # Digital silence is a last sample of 0. A fade is a level that falls to it over the 5 ms: no sample lies above
        # the file's peak under a quarter sine, the slowest of the usual fades (a raised cosine and a straight line lie
        # under it), with one step of the 16 bits for the rounding. A sound cut off while it rings breaks this.
        for kit, sound in ALL:
            with self.subTest(kit=kit, sound=sound):
                samples = self.samples(kit, sound)
                self.assertGreater(len(samples), FADE_FRAMES)
                self.assertEqual(0, samples[-1], "the last sample")
                peak = max(abs(sample) for sample in samples)
                for from_end in range(FADE_FRAMES):
                    bound = peak * math.sin(0.5 * math.pi * from_end / FADE_FRAMES) + 1.0
                    self.assertLessEqual(abs(samples[-1 - from_end]), bound, "%d samples before the end" % from_end)

    def test_no_dc_offset_above_minus_60_dbfs(self):
        for kit, sound in ALL:
            with self.subTest(kit=kit, sound=sound):
                samples = self.samples(kit, sound)
                self.assertLess(db(abs(sum(samples) / len(samples)) / FULL_SCALE), DC_DB, "the mean of the samples, in dBFS")

    def test_the_peak_lies_between_minus_6_and_minus_1_dbfs(self):
        for kit, sound in ALL:
            with self.subTest(kit=kit, sound=sound):
                peak_db = db(max(abs(sample) for sample in self.samples(kit, sound)) / FULL_SCALE)
                self.assertGreaterEqual(peak_db, PEAK_DB[0])
                self.assertLessEqual(peak_db, PEAK_DB[1])

    def test_no_sound_is_longer_than_its_limit(self):
        self.assertAlmostEqual(KIT_SECONDS, sum(MAX_SECONDS.values()), places=9)
        for kit, sound in ALL:
            with self.subTest(kit=kit, sound=sound):
                self.assertLessEqual(len(self.samples(kit, sound)), round(MAX_SECONDS[sound] * RATE), "in frames")

    def test_a_kit_is_at_most_557_kb_and_the_four_at_most_2_6_mb(self):
        total = 0
        for kit in KITS:
            sizes = []
            for sound in SOUNDS:
                path = wav_path(kit, sound)
                self.assertTrue(path.is_file(), "missing: %s" % path)
                sizes.append(path.stat().st_size)
            self.assertLessEqual(sum(sizes), KIT_BYTES, kit)
            total += sum(sizes)
        self.assertLessEqual(total, BUDGET_BYTES)

    def test_the_reference_bar_is_equally_loud_in_the_four_kits(self):
        levels = {}
        for kit in KITS:
            levels[kit] = reference_bar_rms_db({sound: self.samples(kit, sound) for sound in REFERENCE_BAR})
        spread = max(levels.values()) - min(levels.values())
        self.assertLessEqual(spread, LOUDNESS_SPREAD_DB, "the reference bar's RMS in dBFS: %s" % levels)

    def test_a_synthesised_kit_s_two_hats_are_one_instrument(self):
        # Whether an open hat stopped by the closed one sounds like one cymbal is for the ear. What can be held here: a
        # synthesised kit's two hats are the same oscillators through the same filters from the same instant under
        # two envelopes, so they begin as the same wave. (A recorded kit's hats are two strokes on one hi-hat, which
        # no sample shows: the manifest's test holds their sources to one place.)
        for kit, (origin, _) in ORIGIN_AND_LICENCE.items():
            if origin != "synthesised":
                continue
            with self.subTest(kit=kit):
                alike = likeness(self.samples(kit, "closedHat"), self.samples(kit, "openHat"), HATS_ALIKE_FRAMES)
                self.assertGreaterEqual(alike, HATS_ALIKE, "the correlation of the two hats' first 2 ms")


class DrumKitManifestTest(unittest.TestCase):
    """Contract §2: the manifest names exactly the 32 files, with their checksums, origins, licences and sources."""

    def manifest(self) -> dict:
        self.assertTrue(MANIFEST.is_file(), "missing: %s" % MANIFEST)
        return json.loads(MANIFEST.read_text(encoding="utf-8"))

    def entries(self) -> dict[tuple[str, str], dict]:
        sounds = self.manifest()["sounds"]
        self.assertEqual(len(KITS) * len(SOUNDS), len(sounds))
        by_name = {(entry["kit"], entry["sound"]): entry for entry in sounds}
        self.assertEqual({(kit, sound) for kit in KITS for sound in SOUNDS}, set(by_name), "exactly the 32 sounds, each once")
        return by_name

    def test_it_names_exactly_the_32_files_with_their_checksums(self):
        for (kit, sound), entry in self.entries().items():
            with self.subTest(kit=kit, sound=sound):
                self.assertEqual("%s/%s/%s.wav" % (KITS_PATH, kit, sound), entry["file"], "relative to app/")
                path = APP / entry["file"]
                self.assertTrue(path.is_file(), "missing: %s" % path)
                self.assertEqual(hashlib.sha256(path.read_bytes()).hexdigest(), entry["sha256"])

    def test_every_sound_has_its_kit_s_origin_and_licence(self):
        for (kit, sound), entry in self.entries().items():
            with self.subTest(kit=kit, sound=sound):
                self.assertIn(entry["origin"], ("synthesised", "recorded", "derived"))
                self.assertIn(entry["licence"], ("own work", "CC0-1.0"))
                self.assertEqual(ORIGIN_AND_LICENCE[kit], (entry["origin"], entry["licence"]))

    def test_every_recorded_or_derived_sound_has_a_pinned_source(self):
        entries = self.entries()
        for (kit, sound), entry in entries.items():
            with self.subTest(kit=kit, sound=sound):
                if entry["origin"] == "synthesised":
                    self.assertNotIn("source", entry, "the tool is its provenance")
                    continue
                source = entry["source"]
                self.assertEqual({"repository", "commit", "path", "sha256"}, set(source))
                self.assertTrue(source["repository"].startswith("https://github.com/"), source["repository"])
                self.assertRegex(source["commit"], HEX_40, "a commit, not a branch")
                self.assertTrue(source["path"])
                self.assertRegex(source["sha256"], HEX_64)
                if entry["origin"] == "derived":
                    self.assertEqual(entries[("studio", sound)]["source"], source, "Lo-Fi is made of the Studio sound")

    def test_every_source_repository_is_recorded_with_its_licence_as_read(self):
        manifest = self.manifest()
        recorded = {(source["repository"], source["commit"]): source for source in manifest["sources"]}
        used = {(entry["source"]["repository"], entry["source"]["commit"]) for entry in manifest["sounds"] if "source" in entry}
        self.assertTrue(used)
        self.assertEqual(used, set(recorded), "one record per repository and commit, and none unused")
        for key, source in recorded.items():
            with self.subTest(repository=key[0]):
                self.assertEqual("CC0-1.0", source["licence"])
                self.assertIn("CC0 1.0 Universal", source["licenceQuote"], "the licence file's own words")
                self.assertTrue(source["licenceFile"])
                self.assertRegex(source["licenceSha256"], HEX_64)
                self.assertRegex(source["licenceRead"], r"^\d{4}-\d{2}-\d{2}$", "the day it was read")

    def test_a_recorded_kit_s_two_hats_come_from_one_hi_hat(self):
        entries = self.entries()
        for kit in KITS:
            closed, opened = entries[(kit, "closedHat")], entries[(kit, "openHat")]
            if "source" not in closed and "source" not in opened:
                continue
            with self.subTest(kit=kit):
                places = [
                    (entry["source"]["repository"], entry["source"]["commit"], entry["source"]["path"].rpartition("/")[0])
                    for entry in (closed, opened)
                ]
                self.assertEqual(places[0], places[1], "the same directory of the same repository")

    def test_the_licence_inventory_has_a_row_per_kit_and_points_to_the_manifest(self):
        text = LICENCES.read_text(encoding="utf-8")
        self.assertTrue("\n## Bundled sounds\n" in text, "no section 'Bundled sounds' in %s" % LICENCES)
        section = text.split("\n## Bundled sounds\n", 1)[1].split("\n## ", 1)[0]
        rows = [line for line in section.splitlines() if line.startswith("|")]
        for name in ("Studio", "Vintage", "Electro", "Lo-Fi"):
            with self.subTest(kit=name):
                self.assertEqual(1, sum(1 for row in rows if row.startswith("| %s |" % name)), "one row for the kit")
        self.assertIn("tools/kits/manifest.json", section)
        for entry in self.manifest()["sources"]:
            self.assertIn(entry["repository"], section)


if __name__ == "__main__":
    unittest.main()
