#!/usr/bin/env python3
"""Write the tuner's 25 reference recordings, their manifest and their README
(specs/003-instrument-tuner/contracts/reference-sounds.md).

    uv run --with numpy --with soundfile tools/make-tuner-sounds.py --fetch <dir>     # from app/: download, then write
    uv run --with numpy --with soundfile tools/make-tuner-sounds.py --sources <dir>   # from a directory filled so
    uv run --with numpy --with soundfile tools/make-tuner-sounds.py --check --sources <dir>   # writes nothing

The files are shared/ui/src/commonMain/composeResources/files/tuner/<instrument>-<note>.wav (PCM, 48 kHz, mono,
16 bit, 3 s) with README.md beside them; the manifest is tools/tuner/manifest.json.

Every source is a recording dedicated to the public domain (CC0 1.0), pinned below by commit and SHA-256. A note takes
one recording: the note itself where the pack has it, else a neighbour one or two semitones away. Three go further. The
cello's A3 comes from F#3, three semitones up: the pack's own A is nearly all fundamental and sounds hollow beside the
other strings. The 7-string's A1 and B1 come from E2, seven and five semitones down: in the pack's own low C the second harmonic is some 25 dB above the
fundamental, so it reads, and sounds, an octave high. The tool mixes a recording to mono, trims to the attack, retunes
it by resampling (the transposition and the few cents the player was off), cuts it to length, fades and levels it;
a bow stroke is also held at an even level.

--fetch downloads the pinned files and each repository's licence into <dir>, a new directory outside the repository.
--check exits 1 when a committed file is not what a run would write. `python3 -m unittest discover -s tools/tests`
holds the committed files to the manifest with the standard library alone (tools/tests/test_tuner_sounds.py), and
`./gradlew engineHostTest` holds each to within a cent of its note.

numpy for the arithmetic, soundfile to read the sources; neither is shipped or needed in CI.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import struct
import sys
import urllib.parse
import urllib.request
from pathlib import Path
from typing import NamedTuple

import numpy as np

APP = Path(__file__).resolve().parents[1]
SOUNDS_PATH = "shared/ui/src/commonMain/composeResources/files/tuner"  # relative to app/, as the manifest writes it
MANIFEST_PATH = "tools/tuner/manifest.json"
README_PATH = f"{SOUNDS_PATH}/README.md"

RATE = 48000
SECONDS = 3.0
LOUDNESS = -18.0  # of every file, as loudness() hears it
PEAK = 0.89  # never above −1 dBFS
SMALL_SPEAKER_HZ = 300.0  # about where a phone's speaker gives out


class Pack(NamedTuple):
    name: str
    credit: str
    page: str
    repository: str
    commit: str
    folder: str
    licence_file: str


LICENCE_SHA256 = "a2010f343487d3f7618affe54f789f5487602331c0a8d03f49e9a7c547cf0499"  # CC0 1.0 Universal, both packs
LICENCE_READ = "2026-12-28"

PACKS = {
    "guitar": Pack(
        name="Electric Guitar FSBS (clean), version 2026-08-07",
        credit="The FreePats project",
        page="https://freepats.zenvoid.org/ElectricGuitar/clean-electric-guitar.html",
        repository="https://github.com/freepats/electric-guitar-FSBS-clean",
        commit="192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91",
        folder="samples/bridge",
        licence_file="LICENSE.txt",
    ),
    "cello": Pack(
        name="Karoryfer x bigcat cello, version 1.001",
        credit="Karoryfer Lecolds and bigcat instruments; cello played by Kamila Borowiak",
        page="https://shop.karoryfer.com/pages/free-karoryfer-x-bigcat-cello",
        repository="https://github.com/sfzinstruments/karoryfer-bigcat.cello",
        commit="6fd75fbfc1dbb3109bf26220ba1adea46188a18b",
        folder="Samples/sus",
        licence_file="LICENSE",
    ),
}


class Take(NamedTuple):
    file: str
    midi: int  # the note it holds; the cello pack names its octaves one lower (its C1 is C2)
    cents: float  # how far the player was off that note, so that the file reads on pitch in the tuner
    sha256: str


E2 = Take("E2_s1_02.flac", 40, 2.89, "03f25b1aacaead5941e6a57849ba89357225bcd0a4265f91771eb8b3d93841e6")
A2 = Take("A2_s2_04.flac", 45, 2.29, "a40dbfdb868937defae2d4e6f398d52cb36adc6255e1eaf04b5d6e3409738a2c")
C3 = Take("C3_s2_03.flac", 48, 1.65, "476d3c413f5514ca823a3b225a2bf7ed3177f58fb5ad5edee3ef1e6fa4a51fff")
D3 = Take("D3_s3_04.flac", 50, 1.43, "6a4ef45083dbff119607788cf679078ed058a175d6344f2d1a2663f28af32d5e")
G3 = Take("G3_s4_02.flac", 55, 2.43, "61a8a0180034e64186f68a3e364f69e5da7306fc34410d298133f2bf4b9e53c7")
B3 = Take("B3_s5_soft_02.flac", 59, 3.73, "25b6264823db98c72e7e65cf9ad81e054beed59ff1b21336cbf3728157ee1cb3")
E4 = Take("E4_s6_soft_01.flac", 64, -1.21, "ad29c42900cf3fa5b5dcbca6253f55f4d9619cca557c7cff0d4d908775fd63bd")
CELLO_C2 = Take("C1_mp_g.wav", 36, 4.97, "206f70162c473c06174aa502192a2c760c8f02a4259d02de3a7cfc62ab42e895")
CELLO_FSHARP2 = Take("Gb1_mp_d.wav", 42, -4.92, "67f96fe3e1588cbbb69e59609cc82dfab9919cf383a70181b111e0d24b874d78")
CELLO_DSHARP3 = Take("Eb2_mp_d.wav", 51, 0.94, "17ee99a5d4f8211f0829d8dca0cefdda9d2a98206ae7912c1e768c7818e9d969")
CELLO_FSHARP3 = Take("Gb2_mp_g.wav", 54, 0.63, "9acc9253b7574583e90ba35139f5da30428006819aa9b0185a12dc9eaa989862")

SOUNDS = {
    "guitar": {
        "A1": E2, "B1": E2, "D2": E2, "Dsharp2": E2, "E2": E2, "G2": A2, "Gsharp2": A2, "A2": A2, "C3": C3,
        "Csharp3": D3, "D3": D3, "F3": G3, "Fsharp3": G3, "G3": G3, "A3": B3, "Asharp3": B3, "B3": B3,
        "D4": E4, "Dsharp4": E4, "E4": E4,
    },
    "cello": {
        "C2": CELLO_C2, "G2": CELLO_FSHARP2, "D3": CELLO_DSHARP3, "G3": CELLO_FSHARP3, "A3": CELLO_FSHARP3,
    },
}

# The onset (a share of the peak) the file starts at and the fades, in seconds. A pluck starts at its first movement
# and fades away. A bow stroke starts once it speaks and ends abruptly enough that a loop sounds like a new stroke.
SHAPE = {"guitar": (0.03, 0.002, 0.4), "cello": (0.25, 0.02, 0.05)}


def midi_of(note: str) -> int:
    names = ("C", "Csharp", "D", "Dsharp", "E", "F", "Fsharp", "G", "Gsharp", "A", "Asharp", "B")
    return names.index(note[:-1]) + 12 * (int(note[-1]) + 1)


def resample(signal: np.ndarray, step: float, count: int) -> np.ndarray:
    """`count` samples read every `step` input samples, each a Blackman-windowed sinc over 64 input samples. The step
    stays at or about 1, so no lower cutoff is needed."""
    half = 32
    padded = np.concatenate((np.zeros(half), signal, np.zeros(half + 1)))
    offsets = np.arange(-half + 1, half + 1)
    out = np.empty(count)
    for first in range(0, count, 8192):
        place = np.arange(first, min(count, first + 8192)) * step
        whole = place.astype(np.int64)
        distance = offsets[None, :] - (place - whole)[:, None]
        window = 0.42 + 0.5 * np.cos(np.pi * distance / half) + 0.08 * np.cos(2.0 * np.pi * distance / half)
        taps = np.sinc(distance) * np.where(np.abs(distance) < half, window, 0.0)
        taps /= taps.sum(axis=1, keepdims=True)
        out[first : first + len(place)] = (padded[whole[:, None] + offsets[None, :] + half] * taps).sum(axis=1)
    return out


def evening(sound: np.ndarray) -> np.ndarray:
    """The gain that holds a bow stroke, which swells as it goes, at its median level; 9 dB at most, over 300 ms."""
    centres = np.arange(0, len(sound), RATE // 10)
    half = RATE * 3 // 20
    levels = np.array([np.sqrt(np.mean(sound[max(0, centre - half) : centre + half] ** 2)) for centre in centres])
    gains = np.clip(np.median(levels) / levels, 10.0 ** (-9.0 / 20.0), 10.0 ** (9.0 / 20.0))
    return np.interp(np.arange(len(sound)), centres, gains)


def loudness(sound: np.ndarray) -> float:
    """How loud the loudest 400 ms sound, in dB: the K-weighting of ITU-R BS.1770, halfway between a full-range speaker
    and a phone's, which drops most of a low string's fundamental. Plain RMS made the high strings far too loud."""
    z = np.exp(-2j * np.pi * np.fft.rfftfreq(19200))
    shelf = (1.53512485958697 - 2.69169618940638 * z + 1.19839281085285 * z**2) / (1 - 1.69065929318241 * z + 0.73248077421585 * z**2)
    high_pass = (1 - 2 * z + z**2) / (1 - 1.99004745483398 * z + 0.99007225036621 * z**2)
    full = np.abs(shelf * high_pass) ** 2
    ratio = (np.fft.rfftfreq(19200, 1.0 / RATE) / SMALL_SPEAKER_HZ) ** 4
    blocks = np.stack([sound[first : first + 19200] for first in range(0, len(sound) - 19200, 4800)])
    power = np.abs(np.fft.rfft(blocks)) ** 2 * 2.0 / 19200**2
    levels = [10.0 * np.log10((power * weight).sum(axis=1).max()) for weight in (full, full * ratio / (1.0 + ratio))]
    return -0.691 + sum(levels) / 2.0


def make(instrument: str, note: str, take: Take, path: Path) -> bytes:
    import soundfile

    channels, rate = soundfile.read(path, always_2d=True, dtype="float64")
    signal = channels.mean(axis=1)
    onset, fade_in, fade_out = SHAPE[instrument]
    level = np.abs(signal)
    signal = signal[max(0, int(np.argmax(level > onset * level.max())) - int(0.003 * rate)) :]
    step = rate / RATE * 2.0 ** ((midi_of(note) - take.midi - take.cents / 100.0) / 12.0)
    count = int(SECONDS * RATE)
    if count * step > len(signal):
        raise SystemExit(f"{path.name} is too short for {instrument}-{note}")
    sound = resample(signal, step, count)
    sound -= sound.mean()
    if instrument == "cello":
        sound *= evening(sound)
    frames = int(fade_in * RATE)
    sound[:frames] *= np.linspace(0.0, 1.0, frames)
    frames = int(fade_out * RATE)
    sound[-frames:] *= np.cos(np.linspace(0.0, np.pi / 2.0, frames)) ** 2
    sound *= 10.0 ** ((LOUDNESS - loudness(sound)) / 20.0)
    if np.abs(sound).max() > PEAK:
        raise SystemExit(f"{instrument}-{note} cannot be this loud without clipping: lower LOUDNESS")
    data = np.round(sound * 32767.0).astype("<i2").tobytes()
    return (
        b"RIFF" + struct.pack("<I", 36 + len(data)) + b"WAVEfmt " + struct.pack("<IHHIIHH", 16, 1, 1, RATE, RATE * 2, 2, 16)
        + b"data" + struct.pack("<I", len(data)) + data
    )


def raw_url(pack: Pack, path: str) -> str:
    base = pack.repository.replace("https://github.com/", "https://raw.githubusercontent.com/")
    return f"{base}/{pack.commit}/{urllib.parse.quote(path)}"


def pinned(instrument: str) -> dict[str, str]:
    """Every file taken from a pack, with its checksum."""
    pack = PACKS[instrument]
    files = {f"{pack.folder}/{take.file}": take.sha256 for take in SOUNDS[instrument].values()}
    return {pack.licence_file: LICENCE_SHA256, **files}


def fetch(directory: Path) -> None:
    directory.mkdir(parents=True, exist_ok=False)
    for instrument, pack in PACKS.items():
        for path in pinned(instrument):
            target = directory / instrument / path
            target.parent.mkdir(parents=True, exist_ok=True)
            with urllib.request.urlopen(raw_url(pack, path), timeout=60) as response:
                target.write_bytes(response.read())


def verify(directory: Path) -> None:
    for instrument in PACKS:
        for path, sha256 in pinned(instrument).items():
            if hashlib.sha256((directory / instrument / path).read_bytes()).hexdigest() != sha256:
                raise SystemExit(f"{instrument}/{path} is not the pinned file")


def manifest(files: dict[str, bytes]) -> str:
    entries = []
    for instrument, notes in SOUNDS.items():
        pack = PACKS[instrument]
        for note, take in notes.items():
            path = f"{SOUNDS_PATH}/{instrument}-{note}.wav"
            entries.append({
                "file": path,
                "sha256": hashlib.sha256(files[path]).hexdigest(),
                "licence": "CC0-1.0",
                "source": {
                    "repository": pack.repository,
                    "commit": pack.commit,
                    "path": f"{pack.folder}/{take.file}",
                    "sha256": take.sha256,
                },
                "transposedSemitones": midi_of(note) - take.midi,
            })
    return json.dumps({
        "about": "The tuner's reference recordings, one entry per file. Written by tools/make-tuner-sounds.py; do not edit by hand. Paths are relative to app/.",
        "format": "PCM WAV, 48000 Hz, mono, 16 bit",
        "sounds": entries,
    }, indent=2) + "\n"


def readme() -> str:
    lines = [
        "# Tuner reference recordings",
        "",
        "The sounds the tuner plays in By Ear mode, one file per string note. Written by `app/tools/make-tuner-sounds.py`;",
        "edit that script, not this file.",
        "",
        "All of them come from recordings that their authors dedicated to the public domain under",
        "[CC0 1.0 Universal](https://creativecommons.org/publicdomain/zero/1.0/): they may be copied, changed and shipped,",
        "commercially too, without permission or credit. The credit below is given all the same.",
        "",
        "## Authors and sources",
    ]
    for instrument, pack in PACKS.items():
        lines += [
            "",
            f"### {instrument.capitalize()}",
            "",
            f"- **Pack:** {pack.name}",
            f"- **Author:** {pack.credit}",
            f"- **Page:** {pack.page}",
            f"- **Repository:** {pack.repository} (commit `{pack.commit}`)",
            f"- **Licence:** CC0 1.0, [licence file]({pack.repository}/blob/{pack.commit}/{pack.licence_file}), read on {LICENCE_READ}",
        ]
    lines += [
        "",
        "## What was changed",
        "",
        "Each recording was mixed to mono, trimmed to its start, tuned to its note at A4 = 440 Hz, cut to 3 seconds, faded",
        "and set to one loudness; the cello's bow strokes were also evened out. A note that the pack lacks, or holds in a",
        "tone unlike its neighbours, was made from a neighbouring note, shifted by the semitones shown.",
        "",
        "| File | Original recording | Shifted by |",
        "|---|---|---|",
    ]
    for instrument, notes in SOUNDS.items():
        pack = PACKS[instrument]
        for note, take in notes.items():
            shift = midi_of(note) - take.midi
            url = f"{pack.repository}/blob/{pack.commit}/{pack.folder}/{take.file}"
            lines.append(f"| `{instrument}-{note}.wav` | [{take.file}]({url}) | {f'{shift:+d}' if shift else 'none'} |")
    lines += [
        "",
        "The cello pack numbers its octaves one lower than the app does: its `C1` is the app's C2.",
        "",
        "Checksums are in `app/tools/tuner/manifest.json`. Naming and format rules:",
        "`specs/003-instrument-tuner/contracts/reference-sounds.md`.",
    ]
    return "\n".join(lines) + "\n"


def main() -> int:
    parser = argparse.ArgumentParser(description="Write the tuner's reference recordings.")
    where = parser.add_mutually_exclusive_group(required=True)
    where.add_argument("--fetch", type=Path, metavar="DIR", help="download the pinned sources into a new directory")
    where.add_argument("--sources", type=Path, metavar="DIR", help="read the sources from a directory filled by --fetch")
    parser.add_argument("--check", action="store_true", help="write nothing; exit 1 when a committed file is stale")
    arguments = parser.parse_args()
    if arguments.fetch:
        fetch(arguments.fetch)
    directory = arguments.fetch or arguments.sources
    verify(directory)

    files: dict[str, bytes] = {}
    for instrument, notes in SOUNDS.items():
        for note, take in notes.items():
            source = directory / instrument / PACKS[instrument].folder / take.file
            files[f"{SOUNDS_PATH}/{instrument}-{note}.wav"] = make(instrument, note, take, source)
    files[MANIFEST_PATH] = manifest(files).encode()
    files[README_PATH] = readme().encode()

    stale = [path for path, data in files.items() if not (APP / path).is_file() or (APP / path).read_bytes() != data]
    for path in stale:
        print(("stale: " if arguments.check else "wrote ") + path)
        if not arguments.check:
            (APP / path).parent.mkdir(parents=True, exist_ok=True)
            (APP / path).write_bytes(files[path])
    return 1 if arguments.check and stale else 0


if __name__ == "__main__":
    sys.exit(main())
