#!/usr/bin/env python3
"""Write the four bundled drum kits and their manifest (feature 014, research R9;
specs/014-drum-sequencer/contracts/drum-sounds-and-timing.md §1 "The kits' files" and §2 "Origin and the manifest").

    uv run --with numpy --with soundfile tools/make-drum-kits.py                   # from app/: see "What a run writes"
    uv run --with numpy --with soundfile tools/make-drum-kits.py --check           # writes nothing; exit 1 when stale
    uv run --with numpy --with soundfile tools/make-drum-kits.py --report          # the committed files' table
    uv run --with numpy --with soundfile tools/make-drum-kits.py --fetch <dir>     # also the Studio kit, downloaded
    uv run --with numpy --with soundfile tools/make-drum-kits.py --sources <dir>   # also the Studio kit, from <dir>

The 32 files are shared/ui/src/commonMain/composeResources/files/kits/<kit>/<sound>.wav (PCM, 48 kHz, mono, 16 bit)
and the manifest is tools/kits/manifest.json: one entry per sound with its checksum, origin, licence and source.

Where the sounds come from
    Vintage   synthesised here from published figures (the analogue recipes: resonators, enveloped noise, six detuned
              square waves for the metal). The project's own work; this file is its provenance.
    Electro   the same generators, harder and shorter. The project's own work.
    Studio    recordings dedicated to the public domain (CC0 1.0): seven from Virtuosity Drums, the clap from
              body_percussion, both at github.com/sfzinstruments, each file pinned below by commit and SHA-256. Of a
              stereo file one channel is taken (one microphone: the two of a spaced pair, summed, comb the sound). The
              tool trims to the attack, releases the ring into the sound's length, fades and levels, which for the
              clap and the two hats includes holding the attack with a soft clip; nothing else.
    Lo-Fi     derived here from the committed Studio files: slowed by 6 %, saturated, held at 24 kHz, counted in 12
              bits over a noise floor, band-limited to 9 kHz. Own work on CC0 material.

What a run writes
    Vintage, Electro and Lo-Fi are made on every run. Studio is made when its sources are given: --fetch <dir>
    downloads the pinned files (and each repository's LICENSE, which has to say CC0 1.0 Universal) into <dir>, a new,
    empty directory outside the repository, and checks every checksum; --sources <dir> reads a directory filled that
    way (<dir>/<repository>/<path in the repository>). Without either, the committed Studio files are kept, after they
    have been held against the manifest's checksums. Only files whose bytes change are written.

--check
    Writes nothing and exits 1 when a committed file differs from what a run would write (Studio against its sources
    when they are given, otherwise against the manifest's checksums), when a file breaks a rule of the contract's §1,
    or when the manifest is not what a run would write. `python3 -m unittest discover -s tools/tests` holds the same
    rules on the committed files with the standard library alone (tools/tests/test_drum_kits.py); CI runs that.

Exit status
    0 when the run wrote or confirmed the files; 1 when --check found a stale file or any run found a broken rule
    (then nothing is written); 2 when a run that writes could not go on: a source is missing or is not the pinned
    file, a LICENSE does not say CC0 1.0 Universal, the download failed, or a committed Studio file is not the one
    the manifest names (under --check each of these is a failed check, 1).

Deterministic: the noise is a counter hashed in integers (the same on every machine and with every numpy), nothing
depends on the clock, and the files are written byte by byte here, so a second run writes the same bytes. The sums and
the sines are the machine's own; should another machine round one sample the other way, --check names the file and how
far it differs.

numpy for the arithmetic, soundfile to read the FLAC and WAV sources; neither is shipped or needed in CI.
"""
from __future__ import annotations

import argparse
import functools
import hashlib
import io
import json
import math
import os
import struct
import sys
import urllib.parse
import urllib.request
from typing import NamedTuple

import numpy as np

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
APP_DIR = os.path.dirname(SCRIPT_DIR)
REPOSITORY_DIR = os.path.dirname(APP_DIR)
KITS_PATH = "shared/ui/src/commonMain/composeResources/files/kits"  # relative to app/, as the manifest writes it
MANIFEST_PATH = "tools/kits/manifest.json"
COMMAND = "uv run --with numpy --with soundfile tools/make-drum-kits.py"

KITS = ("studio", "vintage", "electro", "lofi")
SOUNDS = ("kick", "snare", "clap", "closedHat", "openHat", "lowTom", "highTom", "crash")  # the wire names
ORIGIN_AND_LICENCE = {  # contract §2: a manifest entry's origin and licence
    "studio": ("recorded", "CC0-1.0"),
    "vintage": ("synthesised", "own work"),
    "electro": ("synthesised", "own work"),
    "lofi": ("derived", "own work"),  # own work on CC0 material: the material is the entry's source
}

# ----------------------------------------------------------------------------------------------------------------------
# The contract's rules (§1)
# ----------------------------------------------------------------------------------------------------------------------

RATE = 48000
FULL_SCALE = 32768.0
ONSET_DB = -40.0  # the first sample above this level...
ONSET_WITHIN = 48  # ...lies within the first 48 samples (1 ms)
FADE_FRAMES = 240  # the last 5 ms fade to digital silence
DC_DB = -60.0
PEAK_DB = (-6.0, -1.0)
MAX_SECONDS = dict(zip(SOUNDS, (0.6, 0.5, 0.5, 0.2, 0.8, 0.7, 0.7, 1.8)))
HEADER_BYTES = 44
KIT_BYTES = 557152  # 5.8 s of 16-bit mono at 48 kHz and eight headers: "557 kB a kit"
BUDGET_BYTES = 2600000  # "at most 2.6 MB on disk"
# The reference bar: 4/4 at 120 BPM, a step is a sixteenth (6000 frames); every hit at the Normal level (−4 dB).
BAR_FRAMES = 96000
STEP_FRAMES = 6000
NORMAL_GAIN = 10.0 ** (-4.0 / 20.0)
REFERENCE_BAR = {"kick": (0, 8), "snare": (4, 12), "closedHat": (0, 2, 4, 6, 8, 10, 12, 14)}
LOUDNESS_SPREAD_DB = 3.0
# One instrument, where it can be measured: a synthesised kit's two hats begin as the same wave (the same oscillators
# through the same filters from the same instant), so their first 2 ms correlate.
HATS_ALIKE_FRAMES = 96
HATS_ALIKE = 0.98

# ----------------------------------------------------------------------------------------------------------------------
# How a sound is finished
# ----------------------------------------------------------------------------------------------------------------------

PRE_ROLL = 24  # samples kept before the first one above −40 dBFS: the attack begins half a millisecond into the file
DC_BLOCK_HZ = 20.0
RELEASE_DB = 54.0  # how far the release has taken the level down where the sound's length ends
TAIL_DB = -60.0  # what lies below this level of the peak at the end is not kept

# ----------------------------------------------------------------------------------------------------------------------
# The Studio kit's sources
# ----------------------------------------------------------------------------------------------------------------------


class Repository(NamedTuple):
    name: str
    url: str
    commit: str  # the head of the default branch on the day the licence was read
    licence_file: str
    licence_sha256: str


class Source(NamedTuple):
    repository: Repository
    path: str
    sha256: str
    channel: str  # "mono", or the one microphone taken of a stereo pair: "left" or "right"


LICENCE_READ = "2026-12-08"
# The words every LICENSE file has to hold (spaces and line ends aside); the manifest quotes them.
LICENCE_QUOTE = (
    "CC0 1.0 Universal",
    "Affirmer hereby overtly, fully, permanently, irrevocably and unconditionally waives, abandons, and surrenders all "
    "of Affirmer's Copyright and Related Rights and associated claims and causes of action, whether now known or "
    "unknown (including existing as well as future claims and causes of action), in the Work",
)

VIRTUOSITY_DRUMS = Repository(
    name="virtuosity_drums",
    url="https://github.com/sfzinstruments/virtuosity_drums",
    commit="9f04cf9a734527edfbb0a4eee1f674e45bbf71bc",
    licence_file="LICENSE",
    licence_sha256="a2010f343487d3f7618affe54f789f5487602331c0a8d03f49e9a7c547cf0499",
)
BODY_PERCUSSION = Repository(
    name="body_percussion",
    url="https://github.com/sfzinstruments/body_percussion",
    commit="4ac9d8966679c648b62fa10a188179e186b97f24",
    licence_file="LICENSE",
    licence_sha256="a2010f343487d3f7618affe54f789f5487602331c0a8d03f49e9a7c547cf0499",
)
REPOSITORIES = (VIRTUOSITY_DRUMS, BODY_PERCUSSION)

# One hit each, dry, from the upper middle of the velocity layers (the crash from the top of its three: the middle
# one is a wash softer than the open hi-hat's hit). The kick and the snare from their close microphones; the hats,
# the toms and the crash from one of the two overheads (the kit has no closer microphone for them): the two hats from
# the same one, the brighter, and each tom and the crash from the one they are louder in. The clap from the channel
# in which its body stands closer to its peak.
STUDIO_SOURCES = {
    "kick": Source(VIRTUOSITY_DRUMS, "Samples/kickmic/kick/kickmic_kick_snoff_vl3_rr3.flac", "c39b4c3263f7e096336aff33acac5087534af7ed9f613aaec007ae733af03d57", "mono"),
    "snare": Source(VIRTUOSITY_DRUMS, "Samples/snaremic/snare/snaremic_snare_center_vl28.flac", "f4a29c85cc19af4e18ff55f0e5e1e758e2dd78ed780dbd745c351937a42cec65", "mono"),
    "clap": Source(BODY_PERCUSSION, "Samples/body/handclap_vl2_rr2.wav", "2a063946e8ea5680b4d3da807439e33653bc1c4a04e161d8734b85637172ef75", "left"),
    "closedHat": Source(VIRTUOSITY_DRUMS, "Samples/oh/hh/oh_hh_closed_vl3_rr1.flac", "328a4d33daf15c72362db234312eba56eda60c1668f5c39a5527d61279793fef", "left"),
    "openHat": Source(VIRTUOSITY_DRUMS, "Samples/oh/hh/oh_hh_open_vl3_rr1.flac", "046d72bfece4891ba114e090961cde55c7a42e9805a5a2a1b8f5f57e76a190fc", "left"),
    "lowTom": Source(VIRTUOSITY_DRUMS, "Samples/oh/ltom/oh_ltom_center_vl12.flac", "6d9e23629216d84655c8d34226d2f42c9bc9ac9095464362ce35c3724c69cd56", "left"),
    "highTom": Source(VIRTUOSITY_DRUMS, "Samples/oh/htom/oh_htom_center_vl12.flac", "562abe7ce8bf85c7c43f308729c9e6f922d54e24b91704a29683151958e9a23a", "right"),
    "crash": Source(VIRTUOSITY_DRUMS, "Samples/oh/crash/oh_crash_crash_vl3_rr1.flac", "28ac4dc5c130175555ef54009f9186e418a664c544c1f996058b5acd3b85ccb9", "left"),
}

# ----------------------------------------------------------------------------------------------------------------------
# Arithmetic
# ----------------------------------------------------------------------------------------------------------------------

BUTTERWORTH = math.sqrt(0.5)
FOURTH_ORDER = (0.5411961001461970, 1.3065629648763766)  # the two sections' Q of a fourth-order Butterworth filter
WARM = 2400  # samples a filter runs before a sound begins, so that the sound starts with the filter already ringing


def db(ratio: float) -> float:
    return 20.0 * math.log10(ratio) if ratio > 0.0 else -math.inf


def gain(level_db: float) -> float:
    return 10.0 ** (level_db / 20.0)


def peak_of(signal: np.ndarray) -> float:
    return float(np.max(np.abs(signal)))


def rms_of(signal: np.ndarray) -> float:
    return math.sqrt(float(np.mean(np.square(signal, dtype=np.float64))))


def unit(signal: np.ndarray) -> np.ndarray:
    """The signal at an RMS level of one third, which puts a noise's peaks near 1: the level the mixes below count in."""
    return signal / (3.0 * rms_of(signal))


def seconds(frames: int) -> np.ndarray:
    return np.arange(frames) / RATE


def noise(label: str, frames: int) -> np.ndarray:
    """White noise in [−1, 1), the same on every machine: SplitMix64 over a counter that starts at the label's hash.
    Integers only, so no library's random generator and no rounding have a say."""
    seed = int.from_bytes(hashlib.sha256(label.encode("utf-8")).digest()[:8], "little")
    with np.errstate(over="ignore"):
        z = np.uint64(seed) + np.arange(1, frames + 1, dtype=np.uint64) * np.uint64(0x9E3779B97F4A7C15)
        z = (z ^ (z >> np.uint64(30))) * np.uint64(0xBF58476D1CE4E5B9)
        z = (z ^ (z >> np.uint64(27))) * np.uint64(0x94D049BB133111EB)
        z = z ^ (z >> np.uint64(31))
    return (z >> np.uint64(11)).astype(np.float64) * (2.0 / 9007199254740992.0) - 1.0


class Section(NamedTuple):
    """One second-order filter section, y = b0·x + b1·x₁ + b2·x₂ − a1·y₁ − a2·y₂ (the Audio EQ Cookbook's forms)."""

    b0: float
    b1: float
    b2: float
    a1: float
    a2: float


def _section(hz: float, q: float, numerator) -> Section:
    w = 2.0 * math.pi * hz / RATE
    alpha = math.sin(w) / (2.0 * q)
    cosine = math.cos(w)
    b0, b1, b2 = numerator(alpha, cosine)
    a0 = 1.0 + alpha
    return Section(b0 / a0, b1 / a0, b2 / a0, -2.0 * cosine / a0, (1.0 - alpha) / a0)


def low_pass(hz: float, q: float = BUTTERWORTH) -> Section:
    return _section(hz, q, lambda alpha, cosine: ((1.0 - cosine) / 2.0, 1.0 - cosine, (1.0 - cosine) / 2.0))


def high_pass(hz: float, q: float = BUTTERWORTH) -> Section:
    return _section(hz, q, lambda alpha, cosine: ((1.0 + cosine) / 2.0, -(1.0 + cosine), (1.0 + cosine) / 2.0))


def band_pass(hz: float, q: float) -> Section:
    """0 dB at the centre."""
    return _section(hz, q, lambda alpha, cosine: (alpha, 0.0, -alpha))


def steep(shape, hz: float) -> tuple[Section, Section]:
    """A fourth-order low or high pass (24 dB an octave)."""
    return shape(hz, FOURTH_ORDER[0]), shape(hz, FOURTH_ORDER[1])


def run(signal: np.ndarray, *sections: Section) -> np.ndarray:
    """The signal through the sections, one after the other, each from rest. A plain loop over Python's own floats: one
    multiplication and one addition at a time in a fixed order, so every machine gives the same bits."""
    values = signal.tolist()
    for b0, b1, b2, a1, a2 in sections:
        x1 = x2 = y1 = y2 = 0.0
        out = []
        append = out.append
        for x in values:
            y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x
            y2 = y1
            y1 = y
            append(y)
        values = out
    return np.array(values, dtype=np.float64)


def saturate(signal: np.ndarray, drive: float) -> np.ndarray:
    """A soft clip: tanh of the signal with its peak at `drive`. 0 leaves the signal alone; 1 is gentle, 3 is hard."""
    if drive <= 0.0:
        return signal
    return np.tanh(signal * (drive / peak_of(signal)))


def resample(signal: np.ndarray, up: int, down: int) -> np.ndarray:
    """The signal at up/down times its rate, band-limited: every output sample is a Blackman-windowed sinc over 64
    input samples around its place (which is kept as a whole number and a fraction of integers, so nothing drifts).
    For up ≥ down, which is all this tool asks: a recording brought up to 48 kHz, a sound slowed down."""
    if up < down:
        raise ValueError("resample() only raises the rate")
    half = 32
    count = len(signal) * up // down
    padded = np.concatenate((np.zeros(half), signal, np.zeros(half + 1)))
    offsets = np.arange(-half + 1, half + 1)
    out = np.empty(count)
    for first in range(0, count, 8192):
        index = np.arange(first, min(count, first + 8192), dtype=np.int64)
        whole = index * down // up
        fraction = (index * down % up) / up
        distance = offsets[None, :] - fraction[:, None]
        window = 0.42 + 0.5 * np.cos(np.pi * distance / half) + 0.08 * np.cos(2.0 * np.pi * distance / half)
        taps = np.sinc(distance) * np.where(np.abs(distance) < half, window, 0.0)
        taps /= taps.sum(axis=1, keepdims=True)
        out[first : first + len(index)] = (padded[whole[:, None] + offsets[None, :] + half] * taps).sum(axis=1)
    return out


# ----------------------------------------------------------------------------------------------------------------------
# The generators (Vintage and Electro)
# ----------------------------------------------------------------------------------------------------------------------

# The metal of the hats and the crash: six square waves at frequencies that share no harmonic.
SQUARES_HZ = (205.3, 304.4, 369.6, 522.7, 540.0, 800.0)
SQUARES_TOP_HZ = 20000.0
CLICK_S = 0.001  # the trigger pulse a kick's attack carries


def ring(tuning_hz: np.ndarray) -> np.ndarray:
    """What a resonator rings with while its tuning moves along `tuning_hz`: a sine whose phase is the running sum of
    the frequency, from 0."""
    cycles = np.concatenate(([0.0], np.cumsum(tuning_hz)[:-1])) / RATE
    return np.sin(2.0 * np.pi * cycles)


def squares(frames: int) -> np.ndarray:
    """The six square waves, summed. Each is built from its odd harmonics below 20 kHz, so nothing folds back from
    above half the rate."""
    t = seconds(frames)
    out = np.zeros(frames)
    for hz in SQUARES_HZ:
        harmonic = 1
        while harmonic * hz < SQUARES_TOP_HZ:
            out += np.sin(2.0 * np.pi * (harmonic * hz) * t) / harmonic
            harmonic += 2
    return out * (4.0 / math.pi / len(SQUARES_HZ))


def kick(label: str, *, length_s, hz, sigh_hz, sigh_s, jump_hz, jump_s, decay_s, click, snap, drive) -> np.ndarray:
    """A resonator at `hz` that a pulse sets ringing: its tuning jumps up by `jump_hz` at the attack and comes back
    within `jump_s`, and sighs down by `sigh_hz` while it decays. `click` is the pulse itself, `snap` a 2 ms burst of
    noise on the attack."""
    frames = round(length_s * RATE)
    t = seconds(frames)
    body = ring(hz + sigh_hz * np.exp(-t / sigh_s) + jump_hz * np.exp(-t / jump_s)) * np.exp(-t / decay_s)
    pulse = np.where(t < CLICK_S, 0.5 - 0.5 * np.cos(2.0 * np.pi * t / CLICK_S), 0.0)
    out = body + click * pulse
    if snap > 0.0:
        out = out + snap * unit(run(noise(label, WARM + frames), high_pass(1500.0))[WARM:]) * np.exp(-t / 0.002)
    return saturate(out, drive)


def snare(
    label: str, *, length_s, low_hz, high_hz, bend, bend_s, low_decay_s, high_decay_s, high,
    wires, wires_from_hz, wires_to_hz, wires_decay_s, drive,
) -> np.ndarray:
    """Two resonators an octave apart (the shell) and enveloped noise (the wires). `bend` is how far above its tuning
    each resonator starts."""
    frames = round(length_s * RATE)
    t = seconds(frames)
    bent = 1.0 + bend * np.exp(-t / bend_s)
    shell = ring(low_hz * bent) * np.exp(-t / low_decay_s) + high * ring(high_hz * bent) * np.exp(-t / high_decay_s)
    hiss = unit(run(noise(label, WARM + frames), high_pass(wires_from_hz), low_pass(wires_to_hz))[WARM:])
    return saturate(shell + wires * hiss * np.exp(-t / wires_decay_s), drive)


def clap(label: str, *, length_s, band_hz, q, from_hz, gap_s, burst_s, tail, tail_s, air, drive) -> np.ndarray:
    """Band-passed noise in three bursts `gap_s` apart, then a tail from where a fourth would be. `air` adds noise
    above 5 kHz under the same envelope."""
    frames = round(length_s * RATE)
    t = seconds(frames)
    source = unit(run(noise(label, WARM + frames), band_pass(band_hz, q), high_pass(from_hz))[WARM:])
    if air > 0.0:
        source = source + air * unit(run(noise(label + "/air", WARM + frames), *steep(high_pass, 5000.0))[WARM:])
    bursts = np.exp(-np.mod(t, gap_s) / burst_s)
    envelope = np.where(t < 3.0 * gap_s, bursts, tail * np.exp(-(t - 3.0 * gap_s) / tail_s))
    return saturate(source * envelope, drive)


@functools.lru_cache(maxsize=None)
def metal(band_hz: float, q: float, from_hz: float, drive: float) -> np.ndarray:
    """The six squares through a band pass and a steep high pass: what a hat is before its envelope, as long as the
    longest hat (made once for a kit's two hats; nobody writes into it). Driven, the sums and differences of the
    partials fill the band, and the high pass is applied once more."""
    out = run(squares(WARM + round(MAX_SECONDS["openHat"] * RATE)), band_pass(band_hz, q), *steep(high_pass, from_hz))
    if drive > 0.0:
        out = run(saturate(out, drive), *steep(high_pass, from_hz))
    return out[WARM:]


def hat(label: str, *, length_s, band_hz, q, from_hz, decay_s, drive) -> np.ndarray:
    """A closed and an open hat are one instrument: the same wave (the same squares through the same filters from the
    same instant) under two envelopes. A hat has no noise, so its label seeds nothing."""
    frames = round(length_s * RATE)
    return metal(band_hz, q, from_hz, drive)[:frames] * np.exp(-seconds(frames) / decay_s)


def crash(label: str, *, length_s, low_hz, high_hz, q, low_decay_s, ping_s, high_decay_s, high, air, drive) -> np.ndarray:
    """The squares in two bands, each with its own envelope: the lower one rings, the upper one pings and then rings.
    `air` adds noise above 6 kHz under the upper band's ring."""
    frames = round(length_s * RATE)
    t = seconds(frames)
    source = squares(WARM + frames)
    low = unit(run(source, band_pass(low_hz, q), high_pass(0.6 * low_hz))[WARM:]) * np.exp(-t / low_decay_s)
    upper_ring = np.exp(-t / high_decay_s)
    upper = unit(run(source, band_pass(high_hz, q), *steep(high_pass, 0.8 * high_hz))[WARM:])
    upper = upper * (0.6 * np.exp(-t / ping_s) + 0.4 * upper_ring)
    out = low + high * upper
    if air > 0.0:
        out = out + air * unit(run(noise(label, WARM + frames), *steep(high_pass, 6000.0))[WARM:]) * upper_ring
    if drive > 0.0:  # what the drive adds below the bands is taken out again
        out = run(saturate(out, drive), high_pass(0.6 * low_hz))
    return out


def tom(label: str, *, length_s, hz, bend, bend_s, decay_s, skin, drive) -> np.ndarray:
    """A decaying sine whose pitch falls to `hz` from `bend` above it, with a little low noise on the attack."""
    frames = round(length_s * RATE)
    t = seconds(frames)
    body = ring(hz * (1.0 + bend * np.exp(-t / bend_s))) * np.exp(-t / decay_s)
    stroke = unit(run(noise(label, WARM + frames), band_pass(5.0 * hz, 0.8))[WARM:]) * np.exp(-t / 0.02)
    return saturate(body + skin * stroke, drive)


GENERATORS = {
    "kick": kick, "snare": snare, "clap": clap, "closedHat": hat, "openHat": hat, "lowTom": tom, "highTom": tom, "crash": crash,
}

# Vintage: the analogue recipes at their published figures (research R9). A kit's two hats share their metal.
VINTAGE_METAL = dict(band_hz=7100.0, q=2.5, from_hz=6000.0, drive=0.0)
VINTAGE = {
    "kick": dict(
        length_s=0.6, hz=50.0, sigh_hz=6.0, sigh_s=0.1, jump_hz=110.0, jump_s=0.006, decay_s=0.09, click=0.45, snap=0.0, drive=1.2,
    ),
    "snare": dict(
        length_s=0.5, low_hz=238.0, high_hz=476.0, bend=0.15, bend_s=0.008, low_decay_s=0.06, high_decay_s=0.032, high=0.55,
        wires=1.0, wires_from_hz=1400.0, wires_to_hz=9000.0, wires_decay_s=0.07, drive=0.8,
    ),
    "clap": dict(
        length_s=0.5, band_hz=1100.0, q=2.2, from_hz=450.0, gap_s=0.010, burst_s=0.0045, tail=0.8, tail_s=0.06, air=0.0, drive=0.8,
    ),
    "closedHat": dict(VINTAGE_METAL, length_s=0.2, decay_s=0.026),
    "openHat": dict(VINTAGE_METAL, length_s=0.8, decay_s=0.13),
    "lowTom": dict(length_s=0.7, hz=90.0, bend=0.45, bend_s=0.045, decay_s=0.12, skin=0.05, drive=0.8),
    "highTom": dict(length_s=0.7, hz=190.0, bend=0.4, bend_s=0.035, decay_s=0.095, skin=0.05, drive=0.8),
    "crash": dict(
        length_s=1.8, low_hz=3440.0, high_hz=7100.0, q=2.0, low_decay_s=0.3, ping_s=0.08, high_decay_s=0.28, high=0.9,
        air=0.0, drive=0.8,
    ),
}

# Electro: the same generators, harder (driven, with steeper bends and noise on the attacks) and shorter; the kick
# lower, the snare noisier.
ELECTRO_METAL = dict(band_hz=8200.0, q=1.8, from_hz=6800.0, drive=2.5)
ELECTRO = {
    "kick": dict(
        length_s=0.6, hz=46.0, sigh_hz=0.0, sigh_s=0.1, jump_hz=190.0, jump_s=0.014, decay_s=0.06, click=0.5, snap=0.25, drive=2.2,
    ),
    "snare": dict(
        length_s=0.5, low_hz=238.0, high_hz=476.0, bend=0.4, bend_s=0.005, low_decay_s=0.04, high_decay_s=0.028, high=0.7,
        wires=1.3, wires_from_hz=2200.0, wires_to_hz=11000.0, wires_decay_s=0.055, drive=2.0,
    ),
    "clap": dict(
        length_s=0.5, band_hz=1500.0, q=1.6, from_hz=600.0, gap_s=0.0085, burst_s=0.0035, tail=0.9, tail_s=0.038, air=0.35, drive=2.0,
    ),
    "closedHat": dict(ELECTRO_METAL, length_s=0.2, decay_s=0.014),
    "openHat": dict(ELECTRO_METAL, length_s=0.8, decay_s=0.075),
    "lowTom": dict(length_s=0.7, hz=88.0, bend=1.1, bend_s=0.022, decay_s=0.07, skin=0.12, drive=2.2),
    "highTom": dict(length_s=0.7, hz=185.0, bend=1.0, bend_s=0.018, decay_s=0.055, skin=0.12, drive=2.2),
    "crash": dict(
        length_s=1.8, low_hz=4000.0, high_hz=8000.0, q=1.6, low_decay_s=0.17, ping_s=0.05, high_decay_s=0.19, high=1.1,
        air=0.3, drive=1.5,
    ),
}
RECIPES = {"vintage": VINTAGE, "electro": ELECTRO}


def synthesised(kit: str, sound: str) -> np.ndarray:
    """One sound of a synthesised kit, before it is finished. The label seeds whatever noise the sound has."""
    return GENERATORS[sound]("%s/%s" % (kit, sound), **RECIPES[kit][sound])


# ----------------------------------------------------------------------------------------------------------------------
# Levels and lengths
# ----------------------------------------------------------------------------------------------------------------------

# Each sound's peak in dBFS (the contract asks for −6 to −1), in the order of SOUNDS. A peak says little about how loud
# a hit is, so the levels are set by two measures: the reference bar is equally loud in the four kits (the kick, the
# snare and the closed hat), and the loudest 50 ms of a sound lie within about 3 dB of each other across the kits.
PEAKS_DB = {
    "studio": dict(zip(SOUNDS, (-1.5, -1.5, -1.5, -5.5, -1.5, -1.5, -1.5, -3.0))),
    "vintage": dict(zip(SOUNDS, (-4.0, -4.0, -3.0, -5.0, -5.0, -4.0, -4.0, -2.5))),
    "electro": dict(zip(SOUNDS, (-3.5, -4.0, -4.0, -4.0, -5.5, -5.0, -5.0, -3.0))),
    "lofi": dict(zip(SOUNDS, (-4.0, -3.5, -3.5, -5.5, -5.5, -3.0, -3.0, -5.5))),
}
# A synthesised sound that still rings where its length ends is released over the last quarter of that length.
SYNTHESIS_RELEASE = 0.25
# How long before its end a recording is released: the drums of the Studio kit ring longer than their lengths allow.
STUDIO_RELEASE_S = dict(zip(SOUNDS, (0.35, 0.15, 0.15, 0.08, 0.55, 0.45, 0.2, 1.4)))
# How hard a recording's attack is held (saturate()'s drive, before the levelling): the palm of the clap and the stick
# on the hats stand 15 to 20 dB above the body of the sound, and levelled by that peak alone the three would be far
# quieter than the rest of the kit. The two hats get the same, as one instrument.
STUDIO_HOLD = {"clap": 2.5, "closedHat": 2.0, "openHat": 2.0}
# Lo-Fi: the figures of the derivation.
LOFI_SLOW = (53, 50)  # 6 % slower, a semitone lower
LOFI_DRIVE = 2.0
LOFI_BEFORE_HOLD_HZ = 10000.0  # a gentle low pass: a little of what lies above still folds back, which is the grit
LOFI_HOLD = 2  # every second sample is held: 24 kHz
LOFI_BITS = 12
LOFI_FLOOR = 0.0075  # the noise floor under a peak of 1 (unit() puts its RMS at a third of this: −52 dB)
LOFI_FLOOR_HZ = (400.0, 5000.0)
LOFI_BAND_HZ = (40.0, 9000.0)
LOFI_HATS_FROM_HZ = 300.0  # the hats' band begins here: without their top, the drums that hummed along would show
LOFI_RELEASE = 0.4  # of the sound's length


def finish(signal: np.ndarray, sound: str, peak_db: float, release_s: float = 0.0) -> np.ndarray:
    """The last step of every sound, which holds the rows of the contract's §1: the 16-bit samples of `signal` without
    its DC, begun PRE_ROLL samples before the first sample that will lie above −40 dBFS, cut to the sound's length,
    released over its last `release_s` seconds, ended where it falls below TAIL_DB of its peak, faded to 0 over the
    last 5 ms and levelled to `peak_db`."""
    out = run(signal, high_pass(DC_BLOCK_HZ))
    peak = peak_of(out)
    onset = int(np.argmax(np.abs(out) > peak * gain(ONSET_DB - peak_db)))
    start = max(0, onset - PRE_ROLL)
    out = out[start : start + round(MAX_SECONDS[sound] * RATE)].copy()
    if start > 0:  # what was cut lay below −40 dBFS; half the pre-roll fades in from it
        lead = PRE_ROLL // 2
        out[:lead] *= 0.5 - 0.5 * np.cos(np.pi * np.arange(lead) / lead)
    if release_s > 0.0:
        frames = min(len(out), round(release_s * RATE))
        out[len(out) - frames :] *= 10.0 ** (-RELEASE_DB / 20.0 * np.square(np.arange(frames) / frames))
    audible = np.nonzero(np.abs(out) > peak * gain(TAIL_DB))[0]
    out = out[: min(len(out), int(audible[-1]) + 1 + FADE_FRAMES)]
    out[len(out) - FADE_FRAMES :] *= 0.5 + 0.5 * np.cos(np.pi * (np.arange(FADE_FRAMES) + 1) / FADE_FRAMES)
    out[-1] = 0.0
    out *= gain(peak_db) / peak_of(out)
    return np.clip(np.rint(out * FULL_SCALE), -32767, 32767).astype(np.int16)


# ----------------------------------------------------------------------------------------------------------------------
# Studio and Lo-Fi
# ----------------------------------------------------------------------------------------------------------------------


class SourcesError(Exception):
    """A source is missing, is not the pinned file, or its licence is not what was read."""


def sha256_of(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def source_file(directory: str, repository: Repository, path: str, sha256: str) -> bytes:
    """The bytes of one pinned file in a sources directory: <directory>/<repository>/<path in the repository>."""
    place = os.path.join(directory, repository.name, *path.split("/"))
    if not os.path.isfile(place):
        raise SourcesError("missing: %s (fill the directory with --fetch)" % place)
    with open(place, "rb") as file:
        data = file.read()
    if sha256_of(data) != sha256:
        raise SourcesError("not the pinned file: %s (SHA-256 %s, pinned %s)" % (place, sha256_of(data), sha256))
    return data


def check_licence(directory: str, repository: Repository) -> None:
    """The repository's licence file is the one that was read, and it says CC0 1.0 Universal in the quoted words."""
    data = source_file(directory, repository, repository.licence_file, repository.licence_sha256)
    words = " ".join(data.decode("utf-8").split())
    for quote in LICENCE_QUOTE:
        if quote not in words:
            raise SourcesError("%s of %s does not say: %s" % (repository.licence_file, repository.url, quote))


def studio_signal(directory: str, sound: str) -> np.ndarray:
    """One microphone of the pinned recording at 48 kHz, from 50 ms before the hit to a little past the sound's
    length."""
    import soundfile  # here, so that a run without sources needs numpy alone

    source = STUDIO_SOURCES[sound]
    data = source_file(directory, source.repository, source.path, source.sha256)
    samples, rate = soundfile.read(io.BytesIO(data), dtype="float64", always_2d=True)
    channels = {"mono": 1, "left": 2, "right": 2}[source.channel]
    if samples.shape[1] != channels:
        raise SourcesError("%s has %d channels, not %d" % (source.path, samples.shape[1], channels))
    signal = samples[:, 1 if source.channel == "right" else 0]
    hit = int(np.argmax(np.abs(signal) > 0.01 * peak_of(signal)))
    signal = signal[max(0, hit - rate // 20) : hit + round((MAX_SECONDS[sound] + 0.1) * rate)]
    if rate != RATE:
        divisor = math.gcd(RATE, rate)
        signal = resample(signal, RATE // divisor, rate // divisor)
    return signal


def lofi_signal(studio: np.ndarray, sound: str) -> np.ndarray:
    """A Studio sound (its finished 16-bit samples) made soft and dusty: slowed, saturated, held at half the rate,
    counted in 12 bits over a floor of noise, band-limited."""
    out = resample(studio.astype(np.float64) / FULL_SCALE, *LOFI_SLOW)
    out = saturate(out, LOFI_DRIVE)
    out = run(out, low_pass(LOFI_BEFORE_HOLD_HZ))
    out = np.repeat(out[::LOFI_HOLD], LOFI_HOLD)[: len(out)]
    floor = run(noise("lofi/" + sound, WARM + len(out)), high_pass(LOFI_FLOOR_HZ[0]), low_pass(LOFI_FLOOR_HZ[1]))[WARM:]
    out = out + LOFI_FLOOR * unit(floor)
    steps = 2.0 ** (LOFI_BITS - 1)
    out = np.rint(out * steps) / steps
    if sound in ("closedHat", "openHat"):
        return run(out, *steep(low_pass, LOFI_BAND_HZ[1]), *steep(high_pass, LOFI_HATS_FROM_HZ))
    return run(out, *steep(low_pass, LOFI_BAND_HZ[1]), high_pass(LOFI_BAND_HZ[0]))


# ----------------------------------------------------------------------------------------------------------------------
# Files
# ----------------------------------------------------------------------------------------------------------------------


def wav_bytes(samples: np.ndarray) -> bytes:
    """A 16-bit mono file at 48 kHz: the 44-byte header and the samples, nothing else, so the bytes are stable."""
    data = samples.astype("<i2").tobytes()
    format_chunk = b"fmt " + struct.pack("<IHHIIHH", 16, 1, 1, RATE, 2 * RATE, 2, 16)
    return b"RIFF" + struct.pack("<I", 36 + len(data)) + b"WAVE" + format_chunk + b"data" + struct.pack("<I", len(data)) + data


def wav_samples(data: bytes) -> np.ndarray:
    """The samples of a file wav_bytes() wrote; ValueError for anything else."""
    frames = max(0, len(data) - HEADER_BYTES) // 2
    if data[:HEADER_BYTES] != wav_bytes(np.zeros(frames, dtype=np.int16))[:HEADER_BYTES] or len(data) != HEADER_BYTES + 2 * frames:
        raise ValueError("not a 48 kHz mono 16-bit PCM file of a 44-byte header and its samples")
    return np.frombuffer(data[HEADER_BYTES:], dtype="<i2").astype(np.int16)


def kit_file(kit: str, sound: str) -> str:
    return "%s/%s/%s.wav" % (KITS_PATH, kit, sound)


def read_committed(path: str):
    place = os.path.join(APP_DIR, *path.split("/"))
    if not os.path.isfile(place):
        return None
    with open(place, "rb") as file:
        return file.read()


def write_if_changed(path: str, data: bytes) -> bool:
    if read_committed(path) == data:
        return False
    place = os.path.join(APP_DIR, *path.split("/"))
    os.makedirs(os.path.dirname(place), exist_ok=True)
    with open(place, "wb") as file:
        file.write(data)
    return True


# ----------------------------------------------------------------------------------------------------------------------
# The rules, measured
# ----------------------------------------------------------------------------------------------------------------------


def broken_rules(samples: np.ndarray, sound: str) -> list[str]:
    """The rows of the contract's §1 that one sound breaks, in words (tools/tests/test_drum_kits.py asks the same)."""
    broken = []
    level = np.abs(samples.astype(np.int64))
    if len(samples) <= FADE_FRAMES:
        return ["shorter than its 5 ms fade"]
    if len(samples) > round(MAX_SECONDS[sound] * RATE):
        broken.append("%.3f s, longer than %.1f s" % (len(samples) / RATE, MAX_SECONDS[sound]))
    peak = int(level.max())
    if not PEAK_DB[0] <= db(peak / FULL_SCALE) <= PEAK_DB[1]:
        broken.append("peak %.2f dBFS, outside %.0f to %.0f" % (db(peak / FULL_SCALE), PEAK_DB[0], PEAK_DB[1]))
    above = np.nonzero(level > FULL_SCALE * gain(ONSET_DB))[0]
    if len(above) == 0 or above[0] >= ONSET_WITHIN:
        broken.append("the first sample above %.0f dBFS is sample %s" % (ONSET_DB, above[0] if len(above) else "none"))
    if samples[-1] != 0:
        broken.append("the last sample is %d, not 0" % samples[-1])
    from_end = np.arange(FADE_FRAMES)
    if np.any(level[::-1][:FADE_FRAMES] > peak * np.sin(0.5 * np.pi * from_end / FADE_FRAMES) + 1.0):
        broken.append("the last 5 ms do not fade to silence")
    if db(abs(float(np.mean(samples))) / FULL_SCALE) >= DC_DB:
        broken.append("DC offset %.1f dBFS" % db(abs(float(np.mean(samples))) / FULL_SCALE))
    return broken


def reference_bar_db(kit: dict[str, np.ndarray]) -> float:
    """The RMS level in dBFS of the reference bar: one bar of 4/4 at 120 BPM with the kick on beats 1 and 3, the snare
    on 2 and 4 and the closed hat on every second step, all at the Normal level."""
    bar = np.zeros(BAR_FRAMES)
    for sound, steps in REFERENCE_BAR.items():
        hit = kit[sound].astype(np.float64) * (NORMAL_GAIN / FULL_SCALE)
        for step in steps:
            start = step * STEP_FRAMES
            bar[start : start + len(hit)] += hit[: BAR_FRAMES - start]
    return db(rms_of(bar))


def likeness(one: np.ndarray, other: np.ndarray, frames: int) -> float:
    """The correlation of two sounds' first `frames` samples: 1 when one is the other at another level."""
    a, b = one[:frames].astype(np.float64), other[:frames].astype(np.float64)
    return float(np.sum(a * b) / math.sqrt(float(np.sum(a * a)) * float(np.sum(b * b))))


def broken_kit_rules(sounds: dict[tuple[str, str], np.ndarray]) -> list[str]:
    """The rows that take a whole kit or all four: the hats, the sizes, the reference bar."""
    broken = []
    for kit in KITS:
        if ORIGIN_AND_LICENCE[kit][0] == "synthesised":  # a recorded kit's hats are one hi-hat by their sources
            alike = likeness(sounds[(kit, "closedHat")], sounds[(kit, "openHat")], HATS_ALIKE_FRAMES)
            if alike < HATS_ALIKE:
                broken.append("%s: the hats are not one instrument (their first 2 ms correlate by %.3f)" % (kit, alike))
        size = sum(HEADER_BYTES + 2 * len(sounds[(kit, sound)]) for sound in SOUNDS)
        if size > KIT_BYTES:
            broken.append("%s: %d bytes, more than %d" % (kit, size, KIT_BYTES))
    total = sum(HEADER_BYTES + 2 * len(samples) for samples in sounds.values())
    if total > BUDGET_BYTES:
        broken.append("the four kits: %d bytes, more than %d" % (total, BUDGET_BYTES))
    bars = [reference_bar_db({sound: sounds[(kit, sound)] for sound in REFERENCE_BAR}) for kit in KITS]
    if max(bars) - min(bars) > LOUDNESS_SPREAD_DB:
        spread = max(bars) - min(bars)
        broken.append("the reference bar differs by %.2f dB between the kits, more than %.0f" % (spread, LOUDNESS_SPREAD_DB))
    return broken


def report(sounds: dict[tuple[str, str], np.ndarray]) -> str:
    """The table of the sounds (the length, the size, the peak, the RMS level of the whole file, the spectrum's centre
    of gravity and its highest line, the first sample above −40 dBFS) and the reference bar's level in each kit."""
    head = ("kit", "sound", "ms", "bytes", "peak dBFS", "RMS dBFS", "centroid Hz", "peak Hz", "onset")
    lines = ["%-8s %-10s %8s %7s %10s %9s %12s %8s %6s" % head]
    for kit in KITS:
        for sound in SOUNDS:
            samples = sounds[(kit, sound)]
            signal = samples.astype(np.float64) / FULL_SCALE
            spectrum = np.abs(np.fft.rfft(signal))
            hz = np.fft.rfftfreq(len(signal), 1.0 / RATE)
            row = (
                kit,
                sound,
                1000.0 * len(samples) / RATE,
                HEADER_BYTES + 2 * len(samples),
                db(peak_of(signal)),
                db(rms_of(signal)),
                float(np.sum(spectrum * hz) / np.sum(spectrum)),
                float(hz[int(np.argmax(spectrum))]),
                int(np.argmax(np.abs(signal) > gain(ONSET_DB))),
            )
            lines.append("%-8s %-10s %8.1f %7d %10.2f %9.2f %12.0f %8.0f %6d" % row)
    total = sum(HEADER_BYTES + 2 * len(samples) for samples in sounds.values())
    lines.append("")
    lines.append("%d files, %d bytes (%.2f MB; at most %.1f MB)" % (len(sounds), total, total / 1e6, BUDGET_BYTES / 1e6))
    bars = {kit: reference_bar_db({sound: sounds[(kit, sound)] for sound in REFERENCE_BAR}) for kit in KITS}
    lines.append("The reference bar's RMS: " + ", ".join("%s %.2f dBFS" % (kit, bars[kit]) for kit in KITS))
    lines.append("Spread %.2f dB (at most %.0f dB)" % (max(bars.values()) - min(bars.values()), LOUDNESS_SPREAD_DB))
    return "\n".join(lines)


# ----------------------------------------------------------------------------------------------------------------------
# The manifest
# ----------------------------------------------------------------------------------------------------------------------

def manifest_text(files: dict[tuple[str, str], bytes]) -> str:
    sounds = []
    for kit in KITS:
        for sound in SOUNDS:
            origin, licence = ORIGIN_AND_LICENCE[kit]
            entry = {"kit": kit, "sound": sound, "file": kit_file(kit, sound), "sha256": sha256_of(files[(kit, sound)])}
            entry.update(origin=origin, licence=licence)
            if origin != "synthesised":  # a derived sound is made of the recording its Studio sound is
                source = STUDIO_SOURCES[sound]
                entry["source"] = {
                    "repository": source.repository.url,
                    "commit": source.repository.commit,
                    "path": source.path,
                    "sha256": source.sha256,
                }
            sounds.append(entry)
    document = {
        "about": "The four bundled drum kits (feature 014), one entry per sound. Written by tools/make-drum-kits.py, "
        "which is the provenance of every synthesised and derived sound; do not edit by hand. Paths are relative to app/.",
        "tool": COMMAND,
        "format": "PCM WAV, %d Hz, mono, 16 bit" % RATE,
        "sources": [
            {
                "repository": repository.url,
                "commit": repository.commit,
                "licence": ORIGIN_AND_LICENCE["studio"][1],
                "licenceFile": repository.licence_file,
                "licenceSha256": repository.licence_sha256,
                "licenceQuote": " […] ".join(LICENCE_QUOTE),
                "licenceRead": LICENCE_READ,
            }
            for repository in REPOSITORIES
        ],
        "sounds": sounds,
    }
    return json.dumps(document, indent=2, ensure_ascii=False) + "\n"


# ----------------------------------------------------------------------------------------------------------------------
# Fetching the sources
# ----------------------------------------------------------------------------------------------------------------------


def fetch(directory: str) -> None:
    """Download the pinned files and each repository's licence file into `directory`, which has to lie outside the
    repository, and hold every one against its SHA-256. A file that is already there and right is not asked for again."""
    target = os.path.realpath(directory)
    if os.path.commonpath([target, os.path.realpath(REPOSITORY_DIR)]) == os.path.realpath(REPOSITORY_DIR):
        raise SourcesError("--fetch wants a directory outside the repository, not %s" % target)
    wanted = [(repository, repository.licence_file, repository.licence_sha256) for repository in REPOSITORIES]
    wanted += [(source.repository, source.path, source.sha256) for source in STUDIO_SOURCES.values()]
    for repository, path, sha256 in wanted:
        place = os.path.join(target, repository.name, *path.split("/"))
        if os.path.isfile(place):
            with open(place, "rb") as file:
                if sha256_of(file.read()) == sha256:
                    continue
        owner_and_name = urllib.parse.urlparse(repository.url).path.strip("/")
        url = "https://raw.githubusercontent.com/%s/%s/%s" % (owner_and_name, repository.commit, urllib.parse.quote(path))
        request = urllib.request.Request(url, headers={"User-Agent": "make-drum-kits"})
        with urllib.request.urlopen(request, timeout=120) as response:
            data = response.read()
        if sha256_of(data) != sha256:
            raise SourcesError("%s is not the pinned file (SHA-256 %s, pinned %s)" % (url, sha256_of(data), sha256))
        os.makedirs(os.path.dirname(place), exist_ok=True)
        with open(place, "wb") as file:
            file.write(data)
        print("fetched %s (%d bytes)" % (url, len(data)))


# ----------------------------------------------------------------------------------------------------------------------
# The run
# ----------------------------------------------------------------------------------------------------------------------


def committed_sounds() -> dict[tuple[str, str], np.ndarray]:
    sounds = {}
    for kit in KITS:
        for sound in SOUNDS:
            data = read_committed(kit_file(kit, sound))
            if data is None:
                raise SourcesError("missing: %s" % kit_file(kit, sound))
            sounds[(kit, sound)] = wav_samples(data)
    return sounds


def committed_studio() -> dict[str, np.ndarray]:
    """The committed Studio files, held against the committed manifest's checksums: what a run without sources keeps."""
    text = read_committed(MANIFEST_PATH)
    if text is None:
        raise SourcesError("no %s yet: the Studio kit needs its sources (--fetch <dir> or --sources <dir>)" % MANIFEST_PATH)
    entries = json.loads(text.decode("utf-8"))["sounds"]
    recorded = {entry["sound"]: entry["sha256"] for entry in entries if entry["kit"] == "studio"}
    sounds = {}
    for sound in SOUNDS:
        path = kit_file("studio", sound)
        data = read_committed(path)
        if data is None:
            raise SourcesError("missing: %s (the Studio kit needs its sources: --fetch <dir> or --sources <dir>)" % path)
        if sha256_of(data) != recorded.get(sound):
            raise SourcesError(
                "%s is not the file the manifest names (SHA-256 %s, the manifest has %s): "
                "remake the Studio kit with --fetch <dir> or --sources <dir>"
                % (path, sha256_of(data), recorded.get(sound))
            )
        sounds[sound] = wav_samples(data)
    return sounds


def make(sources: str | None) -> dict[tuple[str, str], np.ndarray]:
    """The 32 sounds as a run would write them."""
    sounds = {}
    if sources is None:
        studio = committed_studio()
    else:
        for repository in REPOSITORIES:
            check_licence(sources, repository)
        studio = {}
        for sound in SOUNDS:
            held = saturate(studio_signal(sources, sound), STUDIO_HOLD.get(sound, 0.0))
            studio[sound] = finish(held, sound, PEAKS_DB["studio"][sound], STUDIO_RELEASE_S[sound])
    for sound in SOUNDS:
        sounds[("studio", sound)] = studio[sound]
        for kit in RECIPES:
            release = SYNTHESIS_RELEASE * MAX_SECONDS[sound]
            sounds[(kit, sound)] = finish(synthesised(kit, sound), sound, PEAKS_DB[kit][sound], release)
        release = LOFI_RELEASE * MAX_SECONDS[sound]
        sounds[("lofi", sound)] = finish(lofi_signal(studio[sound], sound), sound, PEAKS_DB["lofi"][sound], release)
    return sounds


def difference(committed: bytes, made: bytes) -> str:
    """How a committed file differs from the one a run would write, in words."""
    try:
        old, new = wav_samples(committed), wav_samples(made)
    except ValueError as error:
        return str(error)
    if len(old) != len(new):
        return "%d samples, a run writes %d" % (len(old), len(new))
    apart = np.abs(old.astype(np.int64) - new.astype(np.int64))
    differing = int(np.count_nonzero(apart))
    return "%d of %d samples differ, by at most %d steps of the 16 bits" % (differing, len(old), int(apart.max()))


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description="Write the four bundled drum kits and tools/kits/manifest.json.")
    parser.add_argument(
        "--check", action="store_true", help="write nothing; exit 1 when a committed file is stale or breaks a rule"
    )
    parser.add_argument("--report", action="store_true", help="print the committed files' table and write nothing")
    where = parser.add_mutually_exclusive_group()
    where.add_argument(
        "--fetch",
        metavar="DIR",
        help="download the Studio kit's pinned sources into DIR (a new, empty directory outside the repository), "
        "then use them",
    )
    where.add_argument("--sources", metavar="DIR", help="a directory --fetch filled: make the Studio kit from it too")
    args = parser.parse_args(argv)

    try:
        if args.report:
            print(report(committed_sounds()))
            return 0
        if args.fetch:
            fetch(args.fetch)
        sounds = make(args.fetch or args.sources)
    except (SourcesError, ValueError, OSError) as error:
        print("make-drum-kits: %s" % error, file=sys.stderr)
        return 1 if args.check else 2

    broken = [
        "%s: %s" % (kit_file(kit, sound), rule)
        for (kit, sound), samples in sounds.items()
        for rule in broken_rules(samples, sound)
    ]
    broken += broken_kit_rules(sounds)
    files = {name: wav_bytes(samples) for name, samples in sounds.items()}
    outputs = {kit_file(kit, sound): data for (kit, sound), data in files.items()}
    outputs[MANIFEST_PATH] = manifest_text(files).encode("utf-8")

    print(report(sounds))
    print()
    for rule in broken:
        print("BROKEN  %s" % rule)
    if args.check:
        with_sources = bool(args.fetch or args.sources)
        stale = 0
        for path, data in outputs.items():
            committed = read_committed(path)
            if committed != data:
                stale += 1
                if committed is None:
                    reason = "missing"
                elif path == MANIFEST_PATH:
                    reason = "not what a run writes"
                else:
                    reason = difference(committed, data)
                print("STALE   %s: %s" % (path, reason))
        if broken or stale:
            hint = " with the same sources" if with_sources else " (with --sources <dir> or --fetch <dir> for the Studio kit)"
            print("%d rules broken, %d files stale: run %s%s" % (len(broken), stale, COMMAND, hint))
            return 1
        studio = "made from its sources" if with_sources else "held against the manifest's checksums (no sources given)"
        print("The %d files and the manifest are what a run writes; Studio %s." % (len(files), studio))
        return 0
    if broken:
        print("%d rules broken: nothing written" % len(broken), file=sys.stderr)
        return 1
    written = [path for path, data in outputs.items() if write_if_changed(path, data)]
    for path in written:
        print("wrote %s" % path)
    print("%d of %d files written, the others were as a run writes them." % (len(written), len(outputs)))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
