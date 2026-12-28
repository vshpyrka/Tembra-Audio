"""Tests of the tuner's reference recordings: the committed files against tools/tuner/manifest.json, their README and
specs/003-instrument-tuner/contracts/reference-sounds.md. Standard library only; the pitch of each file is held by
recordings_on_pitch_test in the engine's tests."""
from __future__ import annotations

import hashlib
import json
import re
import unittest
import wave
from pathlib import Path

APP = Path(__file__).resolve().parents[2]
SOUNDS = APP / "shared/ui/src/commonMain/composeResources/files/tuner"
MANIFEST = json.loads((APP / "tools/tuner/manifest.json").read_text())
PRESETS = APP / "shared/core/src/commonMain/kotlin/audio/tembra/core/tuner/TuningPresets.kt"


class TunerSoundsTest(unittest.TestCase):
    def test_the_manifest_names_every_file_and_its_checksum(self):
        entries = {entry["file"]: entry["sha256"] for entry in MANIFEST["sounds"]}
        files = {str(path.relative_to(APP)): hashlib.sha256(path.read_bytes()).hexdigest() for path in SOUNDS.glob("*.wav")}
        self.assertEqual(entries, files)

    def test_every_string_of_every_preset_has_a_file(self):
        presets = re.findall(r'preset\("[^"]+", "[^"]+", Instrument\.(\w+), [^,]+, "([^"]+)"\)', PRESETS.read_text())
        wanted = {f"{instrument.lower()}-{note.replace('#', 'sharp')}.wav" for instrument, notes in presets for note in notes.split()}
        self.assertEqual(25, len(wanted))
        self.assertEqual(wanted, {path.name for path in SOUNDS.glob("*.wav")})

    def test_every_source_is_cc0_and_pinned(self):
        for entry in MANIFEST["sounds"]:
            with self.subTest(entry["file"]):
                self.assertEqual("CC0-1.0", entry["licence"])
                self.assertRegex(entry["source"]["commit"], r"^[0-9a-f]{40}$")
                self.assertRegex(entry["source"]["sha256"], r"^[0-9a-f]{64}$")

    def test_the_readme_names_every_file_and_source(self):
        readme = (SOUNDS / "README.md").read_text()
        for entry in MANIFEST["sounds"]:
            with self.subTest(entry["file"]):
                self.assertIn(f"`{Path(entry['file']).name}`", readme)
                self.assertIn(entry["source"]["repository"], readme)

    def test_every_file_is_three_seconds_of_16_bit_mono_at_48_khz_with_silent_ends(self):
        for path in sorted(SOUNDS.glob("*.wav")):
            with self.subTest(path.name), wave.open(str(path)) as sound:
                self.assertEqual((1, 2, 48000, 144000), sound.getparams()[:4])
                data = sound.readframes(144000)
                for sample in (data[:2], data[-2:]):
                    self.assertLessEqual(abs(int.from_bytes(sample, "little", signed=True)), 32)


if __name__ == "__main__":
    unittest.main()
