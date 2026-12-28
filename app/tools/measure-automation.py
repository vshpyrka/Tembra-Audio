#!/usr/bin/env python3
"""Measure what automation does to the sound on loopback recordings (feature 015;
specs/015-automation/contracts/automation-sound-and-timing.md §7, quickstart §14; SC-003, SC-005). The sibling of
measure-pan-law.py and measure-drum-timing.py.

Each recording holds one clip of the measurement project, the sine that ``--tone`` writes, played from the bar before
it under the track's volume curve. Three things in a recording say where the clip lies and none of them is the
recorder's: the clip's first sample, its last one and the beat's length. So the device's latency does not enter, and
neither does the loopback's gain.

    tools/measure-automation.py --tone tone.wav

writes the project's sine: two bars at 120 BPM (four seconds) of 440 Hz at −12 dBFS, 16 bits at 48 000 frames a
second, the same bytes on every run, and prints their checksum.

    tools/measure-automation.py --ramp ramp.wav --from-db 0 --to-db -24 --bars 2 --bpm 120
                                [--signature 4/4] [--hz 440] [--within 0.5] [--late-within MS] [--json]

reads the level around every tenth of a beat (over half a tenth) along a fade that lies over the whole clip and holds
it to the drawn curve, a straight line of the fader's travel (tools/automation_oracle.py): the largest distance from
the curve in dB is held to ``--within`` (SC-003: 0.5 dB). The level is counted from the clip's louder end, which
stands for the level drawn there, and the clip is found by that end: by its first sample when the fade goes down, by
its last when it goes up. A level more than 48 dB under the louder end is printed and not held: the recording's own
noise is read there. ``--from-db=-inf`` is silence.

A second figure says how late the fade is, in ms: the shift in time that brings the levels closest to the curve. The
level cannot say it (5 ms of this fade are 0.04 dB), so it is read from the fade's shape alone, and a fade that is
one straight line in dB has none (late and quieter look the same there) and says ``null``. It is printed, and held
only when ``--late-within`` gives its bound: it is a fine reading. Along the fade from 0 to −24 dB the shape is the
taper's knot at −12 dB, where a millisecond is 0.003 dB between the levels on its two sides; noise 50 dB under the
tone moves the figure by half a millisecond, and a recorder whose gain differs by a hundredth of a decibel between
the two sides by almost four. On a file without either (a rendered one, a digital loopback) it is good to 0.05 ms.
Whether a change comes on its sample is what ``--step`` measures, on any recording.

    tools/measure-automation.py --step step.wav --bpm 120 [--hz 440] [--within 1.0] [--json]

finds the clip's first sample and the beginning of the first sudden change of the level after it, and holds the time
between them to one beat (``--within``, SC-005: 1 ms). The beginning is where the change's own line, drawn through
the quarter and the three quarters of its way, leaves the level before it; the line's length is printed too (10 ms as
the engine spreads a sudden change). A change shorter than 2 ms is read up to 0.6 ms early, and its length as 1.1 ms
at the least: the level is followed over half a period of the tone. A level that falls to silence is the clip's end.

    tools/measure-automation.py --zipper sweep.wav --hz 440 [--within 1.0] [--json]

gives the largest step in the level of a tone under a moving volume: the largest distance of a sample from where the
tone alone would put it after the two samples before it (2·cos w times the last less the one before), which is
nothing while the level stands, next to nothing while it glides, and the step itself where the level jumps. It is
read where the tone sounds, clear of the clip's own two ends, and held to the step a 10 ms ramp of the tone's peak
makes in a sample, ``--within`` times, plus what the recording's own noise reads as (eight times the median step,
printed with the number of ramp steps it is: a step in the level smaller than that is not seen in this recording).
Run on the recording of the same sweep made by hand it gives the hand's figure, and ``--within`` takes it.
The figures of feature 012's sweep check (measure-pan-law.py --sweep: the largest step between two samples, the
sine's own, the bound) are printed beside it and not held: that check does not see a step in the level under the
sine's own slope, and a recording's noise alone can fail it.

Exit status 0 within the bounds, 1 outside them, 2 for a file that cannot be read or a clip that cannot be found.
Standard library only.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
import struct
import sys
import wave
from dataclasses import dataclass

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, SCRIPT_DIR)

import automation_oracle as oracle  # noqa: E402  (the path above comes first)

# The measurement project's sine (quickstart §14).
TONE_RATE = 48000
TONE_HZ = 440
TONE_DBFS = -12.0
TONE_SECONDS = 4  # two bars at 120 BPM in 4/4

RAMP_SECONDS = 0.010       # what the engine spreads a sudden change over, and a strip's ramp to a hand's value
LEVEL_PERIODS = 4          # the shortest stretch a level along a fade is read from, in periods of the tone
LEVEL_PLACES = 5           # the places of such a stretch at which the drawn curve is read
EDGE_SECONDS = 0.001       # kept clear of the clip's two ends, where a recording's filters ring
HELD_ABOVE_DB = -48.0      # under the louder end: below it a level is printed and not held
LATE_SEARCH_MS = 50.0      # how far a fade's place is looked for on either side
ONE_LINE_DB_PER_SECOND = 0.5  # slopes that differ by less are one straight line: the fade's place cannot be read
NOISE_MEDIANS = 8.0        # the largest step a recording's noise reads as, in medians of the steps
RAW_STEP_MARGIN = 1e-4     # feature 012's allowance on the largest step between two samples


class Unreadable(Exception):
    """A file that cannot be read or written, or a clip that cannot be found: exit status 2."""


@dataclass
class Audio:
    rate: int
    channels: int
    samples: list[float]  # the louder channel, −1…1


def read_wav(path: str) -> Audio:
    try:
        with wave.open(path, "rb") as wav:
            rate = wav.getframerate()
            channels = wav.getnchannels()
            width = wav.getsampwidth()
            raw = wav.readframes(wav.getnframes())
    except (OSError, EOFError, wave.Error) as error:
        raise Unreadable(f"{path}: {error}") from error
    if width == 2:
        values = struct.unpack(f"<{len(raw) // 2}h", raw)
        scale = 32768.0
    elif width == 4:
        values = struct.unpack(f"<{len(raw) // 4}i", raw)
        scale = 2147483648.0
    elif width == 3:
        values = [int.from_bytes(raw[i:i + 3], "little", signed=True) for i in range(0, len(raw) - 2, 3)]
        scale = 8388608.0
    else:
        raise Unreadable(f"{path}: unsupported sample width {width}")
    if rate <= 0 or channels <= 0:
        raise Unreadable(f"{path}: no rate or no channel")
    sides = [[v / scale for v in values[c::channels]] for c in range(channels)]
    loudest = max(sides, key=lambda side: sum(s * s for s in side))
    if not loudest:
        raise Unreadable(f"{path}: no samples")
    offset = sum(loudest) / len(loudest)  # a recorder's own, which is no part of the tone
    return Audio(rate, channels, [s - offset for s in loudest])


def db(value: float) -> float | None:
    """20·log10 of an amplitude; None for nothing."""
    return 20.0 * math.log10(value) if value > 0.0 else None


def median(values: list[float]) -> float:
    ordered = sorted(values)
    return ordered[len(ordered) // 2] if ordered else 0.0


# --- The tone's level, sample by sample -------------------------------------------------------------------------------


def pair_levels(samples: list[float], rate: int, hz: float) -> list[float]:
    """The tone's level between each two neighbouring samples. Two samples of a sine of a known pitch give its level
    exactly, A²·sin²w = x₁² + x₀² − 2·x₁·x₀·cos w, so a level that moves is followed sample by sample; entry k lies
    between samples k and k + 1."""
    omega = 2.0 * math.pi * hz / rate
    cosine = math.cos(omega)
    sine_squared = math.sin(omega) ** 2
    levels = [0.0] * max(0, len(samples) - 1)
    for k in range(len(levels)):
        a, b = samples[k], samples[k + 1]
        square = (a * a + b * b - 2.0 * a * b * cosine) / sine_squared
        levels[k] = math.sqrt(square) if square > 0.0 else 0.0
    return levels


def envelope(levels: list[float], box: int) -> list[float]:
    """The mean of [box] neighbouring levels, half a period of the tone: short enough to follow a change that takes a
    few milliseconds, long enough to even out what the recording's noise does to two samples. Entry i is the level at
    sample i + box / 2."""
    count = len(levels) - box + 1
    if count <= 0:
        return []
    total = sum(levels[:box])
    means = [total / box]
    for i in range(1, count):
        # A running sum, made afresh every so often: what the additions round away does not stay in the silence after a tone.
        total = sum(levels[i:i + box]) if i % 4096 == 0 else total + levels[i + box - 1] - levels[i - 1]
        means.append(total / box)
    return means


def crossing(track: list[float], start: int, stop: int, level: float, rising: bool) -> float | None:
    """Where [track] first passes [level] from [start] on, between two of its entries in a straight line."""
    for i in range(max(1, start), min(stop, len(track))):
        before, after = track[i - 1], track[i]
        if (rising and before < level <= after) or (not rising and before > level >= after):
            return i - 1 + (level - before) / (after - before)
    return None


def silence_gate(track: list[float], rate: int, noises: float = 4.0, of_peak: float = 0.02) -> float:
    """The level under which the recording is silent: [noises] times what its first 50 ms read as (a recording's noise
    reads as a level too), and never less than the share [of_peak] of the tone at its loudest."""
    peak = max(track, default=0.0)
    if peak <= 0.0:
        raise Unreadable("no tone in the recording")
    return max(noises * median(track[:max(1, int(0.05 * rate))]), of_peak * peak)


def clip_start(track: list[float], box: int, rate: int) -> tuple[float, float]:
    """The sample where the clip begins, and the tone's level right after it. The clip's first sample is where the
    level is halfway up from the silence before it: a recording's filters spread the edge evenly to both sides."""
    gate = silence_gate(track, rate, noises=2.0)
    if gate >= 0.5 * max(track):
        raise Unreadable("the recording does not begin and end in silence: record from the bar before the clip to after its end")
    rough = next(i for i, value in enumerate(track) if value >= gate)
    if rough + 4 * box > len(track):
        raise Unreadable("the recording ends inside the clip's first milliseconds")
    level = median(track[rough + 2 * box:rough + 4 * box])
    at = crossing(track, rough - 2 * box, rough + 4 * box, 0.5 * level, rising=True)
    if at is None:
        raise Unreadable("the clip's first sample was not found")
    return at + box / 2.0, level


def tone_tracks(audio: Audio, hz: float) -> tuple[list[float], int]:
    if not (0.0 < hz < audio.rate / 4.0):
        raise Unreadable(f"a tone of {hz} Hz cannot be read at {audio.rate} frames a second")
    box = max(2, round(audio.rate / hz / 2.0))
    return envelope(pair_levels(audio.samples, audio.rate, hz), box), box


def tone_level(samples: list[float], start: int, stop: int, omega: float) -> float:
    """The level of the tone in samples[start:stop]: of the sine of that pitch that lies closest to them (least
    squares), which hears next to nothing of the recording's noise."""
    cc = ss = cs = xc = xs = 0.0
    for n in range(start, stop):
        c, s, x = math.cos(omega * n), math.sin(omega * n), samples[n]
        cc += c * c
        ss += s * s
        cs += c * s
        xc += x * c
        xs += x * s
    determinant = cc * ss - cs * cs
    if determinant <= 0.0:
        return 0.0
    return math.hypot((xc * ss - xs * cs) / determinant, (xs * cc - xc * cs) / determinant)


# --- The project's sine -------------------------------------------------------------------------------------------------


def write_tone(path: str) -> dict:
    """Two bars at 120 BPM of 440 Hz at −12 dBFS. The phase is counted in whole numbers, so every run and every
    machine rounds the same 1 200 values."""
    peak = 10.0 ** (TONE_DBFS / 20.0)
    frames = TONE_SECONDS * TONE_RATE
    values = [round(32767 * peak * math.sin(2.0 * math.pi * ((TONE_HZ * n) % TONE_RATE) / TONE_RATE)) for n in range(frames)]
    try:
        with wave.open(path, "wb") as wav:
            wav.setnchannels(1)
            wav.setsampwidth(2)
            wav.setframerate(TONE_RATE)
            wav.writeframes(struct.pack(f"<{frames}h", *values))
        with open(path, "rb") as written:
            digest = hashlib.sha256(written.read()).hexdigest()
    except OSError as error:
        raise Unreadable(f"{path}: {error}") from error
    return {
        "mode": "tone",
        "file": path,
        "rate": TONE_RATE,
        "frames": frames,
        "seconds": float(TONE_SECONDS),
        "hz": TONE_HZ,
        "dbfs": TONE_DBFS,
        "sha256": digest,
        "ok": True,
    }


# --- A fade against the drawn curve ---------------------------------------------------------------------------------------


def beats_in_bar(signature: str) -> float:
    try:
        count, unit = signature.split("/")
        beats = int(count) * 4.0 / int(unit)
    except (ValueError, ZeroDivisionError) as error:
        raise Unreadable(f"a time signature is n/d: {signature}") from error
    if beats <= 0.0:
        raise Unreadable(f"a time signature is n/d: {signature}")
    return beats


def ramp_report(path: str, audio: Audio, from_db: float, to_db: float, bars: float, bpm: float, signature: str, hz: float,
                within: float, late_within: float | None) -> dict:
    if math.isnan(from_db) or math.isnan(to_db) or max(from_db, to_db) > oracle.FADER_KNOTS[0][1] or max(from_db, to_db) == oracle.SILENCE:
        raise Unreadable("a fade's levels are a fader's, silence to +6 dB, and one of them sounds")
    if not (bpm > 0.0 and bars > 0.0):
        raise Unreadable("a fade has a tempo and a length in bars")
    rate = audio.rate
    samples = audio.samples
    beat = 60.0 / bpm
    total_beats = bars * beats_in_bar(signature)
    length = total_beats * beat * rate
    track, box = tone_tracks(audio, hz)

    # The clip is found by its louder end, the one a recording shows: its first sample, or its last one read backwards.
    from_end = to_db > from_db
    if from_end:
        backwards = Audio(rate, audio.channels, samples[::-1])
        reversed_track, _ = tone_tracks(backwards, hz)
        end = (len(samples) - 1) - clip_start(reversed_track, box, rate)[0]
        onset = end - length
    else:
        onset = clip_start(track, box, rate)[0]
        end = onset + length
    if onset < -1.0 or end > len(samples) + 1.0:
        raise Unreadable(f"the recording does not hold {bars:g} bars at {bpm:g} BPM around the clip")

    # The drawn curve by the oracle's laws: a straight stretch is the fader's travel moved at an even speed.
    travel_from = oracle.travel_of(oracle.VOLUME, from_db)
    travel_to = oracle.travel_of(oracle.VOLUME, to_db)
    seconds_long = total_beats * beat

    def drawn(seconds: float) -> float:
        """The drawn level, dB, at a time from the clip's first sample; silence is −inf."""
        share = min(1.0, max(0.0, seconds / seconds_long))
        return oracle.value_of(oracle.VOLUME, travel_from + (travel_to - travel_from) * share)

    # The level around every tenth of a beat, over half a tenth; at the two ends, just inside the clip.
    omega = 2.0 * math.pi * hz / rate
    tenth = beat * rate / 10.0
    window = max(8, min(max(round(LEVEL_PERIODS * rate / hz), round(tenth / 2.0)), int(tenth)))
    edge = round(EDGE_SECONDS * rate)
    count = round(total_beats * 10.0)
    first, last = math.ceil(max(0.0, onset)) + edge, min(len(samples), math.floor(end)) - edge
    if last - first < window:
        raise Unreadable("the clip is too short to read a level from")
    loud = max(from_db, to_db)
    floor_db = loud + HELD_ABOVE_DB
    stretches = []  # of every tenth: where its stretch begins and ends in seconds from the clip's first sample, and its level
    for k in range(count + 1):
        start = min(max(round(onset + k * tenth - window / 2.0), first), last - window)
        stretches.append(((start - onset) / rate, (start + window - 1 - onset) / rate, tone_level(samples, start, start + window, omega)))

    def drawn_over(begin: float, finish: float, late: float = 0.0) -> float | None:
        """What a stretch of the drawn curve reads as, dB: the level a sine under it has is the mean of its gain. None
        where the stretch is silent."""
        gains = [oracle.gain_of_db(drawn(begin + (finish - begin) * (j + 0.5) / LEVEL_PLACES - late)) for j in range(LEVEL_PLACES)]
        return db(sum(gains) / LEVEL_PLACES)

    def held(begin: float, finish: float) -> bool:
        over = drawn_over(begin, finish)
        return over is not None and over >= floor_db

    anchor = stretches[-1] if from_end else stretches[0]
    anchor_db = db(anchor[2])
    if anchor_db is None or not held(anchor[0], anchor[1]):
        raise Unreadable("no tone at the fade's louder end")
    gain = anchor_db - drawn_over(anchor[0], anchor[1])  # the loopback's own gain: the louder end stands for the level drawn there

    points = []
    largest = 0.0
    largest_at = None
    for k, (begin, finish, level) in enumerate(stretches):
        place = k / 10.0
        expected = drawn(place * beat)
        level_db = db(level)
        if level_db is None or not held(begin, finish):
            points.append({"beat": place, "db": None if level_db is None else round(level_db - gain, 3),
                           "expectedDb": None if expected == oracle.SILENCE else round(expected, 3), "distanceDb": None})
            continue
        distance = level_db - gain - drawn_over(begin, finish)
        points.append({"beat": place, "db": round(expected + distance, 3), "expectedDb": round(expected, 3), "distanceDb": round(distance, 3)})
        if abs(distance) >= largest:
            largest = abs(distance)
            largest_at = place

    late = fade_late_ms([(begin, finish, db(level)) for begin, finish, level in stretches if level > 0.0 and held(begin, finish)], drawn_over, floor_db)
    ok = largest <= within and (late is None or late_within is None or abs(late) <= late_within)
    return {
        "mode": "ramp",
        "file": path,
        "rate": rate,
        "channels": audio.channels,
        "hz": hz,
        "bpm": bpm,
        "bars": bars,
        "fromDb": None if from_db == oracle.SILENCE else from_db,
        "toDb": None if to_db == oracle.SILENCE else to_db,
        "onsetS": round(onset / rate, 6),
        "points": points,
        "largestDb": round(largest, 3),
        "largestAtBeat": largest_at,
        "lateMs": None if late is None else round(late, 3),
        "within": within,
        "lateWithin": late_within,
        "ok": ok,
    }


def fade_late_ms(levels: list[tuple], drawn_over, floor_db: float) -> float | None:
    """How late the fade is: the shift in time, ms, at which the measured levels (each a stretch's beginning, its end
    and its level in dB) lie closest to the drawn curve, least squares, with the loopback's gain left free. None where
    the curve is one straight line in dB under the levels: there a shift and a gain are the same thing."""
    if len(levels) < 3:
        return None

    def curve(begin: float, finish: float, late: float) -> float:
        over = drawn_over(begin, finish, late)
        return floor_db if over is None else max(over, floor_db)

    slopes = [(curve(begin, finish, -0.001) - curve(begin, finish, 0.001)) / 0.002 for begin, finish, _ in levels]
    if max(slopes) - min(slopes) < ONE_LINE_DB_PER_SECOND:
        return None

    def miss(late_ms: float) -> float:
        differences = [level - curve(begin, finish, late_ms / 1000.0) for begin, finish, level in levels]
        mean = sum(differences) / len(differences)
        return sum((d - mean) ** 2 for d in differences)

    best = min((float(ms) for ms in range(-round(LATE_SEARCH_MS), round(LATE_SEARCH_MS) + 1)), key=miss)
    low, high = best - 1.0, best + 1.0
    for _ in range(24):  # the miss has one hollow between two neighbours of the grid: narrowed by thirds
        third = (high - low) / 3.0
        if miss(low + third) <= miss(high - third):
            high -= third
        else:
            low += third
    return (low + high) / 2.0


# --- A sudden change against the beat -----------------------------------------------------------------------------------


def step_report(path: str, audio: Audio, bpm: float, hz: float, within: float) -> dict:
    if not bpm > 0.0:
        raise Unreadable("a beat has a tempo")
    rate = audio.rate
    track, box = tone_tracks(audio, hz)
    onset, level = clip_start(track, box, rate)

    # The first place after the clip's start where the level has left what it was by a tenth.
    settled = int(onset) + 3 * box
    rough = next((i for i in range(settled, len(track)) if abs(track[i] - level) > 0.1 * level), None)
    if rough is None:
        raise Unreadable("no sudden change after the clip's first sample")
    around = int(0.020 * rate)
    after_from, after_to = rough + int(0.030 * rate), rough + int(0.060 * rate)
    if after_to > len(track):
        raise Unreadable("the recording ends inside the sudden change")
    # The levels before and after it, each over 30 ms and by the reading that hears next to nothing of the noise.
    omega = 2.0 * math.pi * hz / rate
    before_from = max(settled, rough - 3 * around)
    before = tone_level(audio.samples, before_from, rough - around, omega) if rough - around - before_from >= 2 * box else level
    after = tone_level(audio.samples, after_from, after_to, omega)
    silence = tone_level(audio.samples, 0, max(2 * box, int(0.05 * rate)), omega)
    if after < max(4.0 * silence, 0.005 * before):
        raise Unreadable("the level falls to silence and not to another level: the clip's end, with no sudden change before it")
    if before <= 0.0 or after == before:
        raise Unreadable("no level before the sudden change, or the same after it")

    # The change's own line through the quarter and the three quarters of its way, taken back to the level before.
    rising = after > before
    quarter = crossing(track, max(settled, rough - around), after_to, before + 0.25 * (after - before), rising)
    if quarter is None:
        raise Unreadable("the sudden change was not found")
    three_quarters = crossing(track, int(quarter) + 1, after_to, before + 0.75 * (after - before), rising)
    if three_quarters is None:
        raise Unreadable("the sudden change does not arrive")
    length = 2.0 * (three_quarters - quarter)
    change = quarter - length / 4.0 + box / 2.0

    beat_ms = 60000.0 / bpm
    interval_ms = (change - onset) / rate * 1000.0
    error_ms = interval_ms - beat_ms
    return {
        "mode": "step",
        "file": path,
        "rate": rate,
        "channels": audio.channels,
        "hz": hz,
        "bpm": bpm,
        "beatMs": round(beat_ms, 3),
        "onsetS": round(onset / rate, 6),
        "changeS": round(change / rate, 6),
        "intervalMs": round(interval_ms, 3),
        "errorMs": round(error_ms, 3),
        "lengthMs": round(length / rate * 1000.0, 3),
        "changeDb": round(20.0 * math.log10(after / before), 3),
        "within": within,
        "ok": abs(error_ms) <= within,
    }


# --- Zipper noise -----------------------------------------------------------------------------------------------------


def zipper_report(path: str, audio: Audio, hz: float, within: float) -> dict:
    rate = audio.rate
    samples = audio.samples
    peak = max((abs(s) for s in samples), default=0.0)
    if peak <= 0.0 or len(samples) < 3:
        raise Unreadable("no tone in the recording")
    if not (0.0 < hz < rate / 2.0):
        raise Unreadable(f"a tone of {hz} Hz cannot be read at {rate} frames a second")
    # Where the tone sounds, clear of the clip's own two ends: a clip that begins or ends is a step of its own.
    track, box = tone_tracks(audio, hz)
    gate = silence_gate(track, rate)
    sounding = [i for i, value in enumerate(track) if value >= gate]
    clear = round(rate / hz) + round(EDGE_SECONDS * rate)
    first = max(2, sounding[0] + box // 2 + clear)
    last = min(len(samples), sounding[-1] + box // 2 - clear)
    if last - first < 2 * box:
        raise Unreadable("the tone is too short to read")
    turn = 2.0 * math.cos(2.0 * math.pi * hz / rate)
    beside = [abs(samples[n] - turn * samples[n - 1] + samples[n - 2]) for n in range(first, last)]
    level_step = max(beside)
    at = beside.index(level_step) + first
    ramp_step = peak / (RAMP_SECONDS * rate)
    noise_step = NOISE_MEDIANS * median(beside)
    allowed_level = within * ramp_step + noise_step
    # Feature 012's sweep check on the same samples, for the figure of the same sweep made by hand. It is not held
    # here: a step that passes it can still be a step in the level, and a recording's noise alone can fail it.
    largest = max(abs(samples[n] - samples[n - 1]) for n in range(first, last))
    sine_step = 2.0 * math.pi * hz * peak / rate
    allowed = sine_step + ramp_step + RAW_STEP_MARGIN
    return {
        "mode": "zipper",
        "file": path,
        "rate": rate,
        "channels": audio.channels,
        "hz": hz,
        "peak": round(peak, 6),
        "levelStep": round(level_step, 6),
        "levelStepAtS": round(at / rate, 6),
        "rampStep": round(ramp_step, 6),
        "overRamp": round(level_step / ramp_step, 3),
        "noiseStep": round(noise_step, 6),
        "noiseOverRamp": round(noise_step / ramp_step, 3),
        "allowedLevelStep": round(allowed_level, 6),
        "largestStep": round(largest, 6),
        "sineStep": round(sine_step, 6),
        "allowedStep": round(allowed, 6),
        "largestStepAllowed": largest <= allowed,
        "within": within,
        "ok": level_step <= allowed_level,
    }


# --- The forms ----------------------------------------------------------------------------------------------------------


def describe(result: dict) -> str:
    mode = result["mode"]
    verdict = "OK" if result["ok"] else "beyond the bound"
    if mode == "tone":
        return (f"{result['file']}: {result['seconds']:g} s of {result['hz']} Hz at {result['dbfs']:g} dBFS, {result['frames']} frames at "
                f"{result['rate']}\nsha256 {result['sha256']}")
    if mode == "ramp":
        if result["lateMs"] is None:
            late = "the fade's place cannot be read from one straight line"
        elif result["lateWithin"] is None:
            late = f"the fade reads {result['lateMs']:+.3f} ms late (not held: --late-within holds it)"
        else:
            late = f"the fade reads {result['lateMs']:+.3f} ms late (bound {result['lateWithin']:g} ms)"
        lines = [
            f"{result['file']}: the clip begins at {result['onsetS']:.4f} s",
            f"largest distance from the drawn curve {result['largestDb']} dB at beat {result['largestAtBeat']} (bound {result['within']:g} dB); {late}",
        ]
        for point in result["points"]:
            if point["beat"] != int(point["beat"]):
                continue  # the whole beats; --json holds every tenth
            level = "silence" if point["db"] is None else f"{point['db']:+8.3f} dB"
            drawn = "silence" if point["expectedDb"] is None else f"{point['expectedDb']:+8.3f} dB"
            distance = "not held" if point["distanceDb"] is None else f"{point['distanceDb']:+.3f} dB"
            lines.append(f"  beat {point['beat']:4.1f}  {level}  drawn {drawn}  {distance}")
        return "\n".join(lines + [verdict])
    if mode == "step":
        return "\n".join([
            f"{result['file']}: the clip begins at {result['onsetS']:.4f} s, a change of {result['changeDb']:+.1f} dB at {result['changeS']:.4f} s",
            f"{result['intervalMs']} ms after the clip's first sample against a beat of {result['beatMs']} ms: {result['errorMs']:+.3f} ms "
            f"(bound {result['within']:g} ms); the change takes {result['lengthMs']} ms",
            verdict,
        ])
    return "\n".join([
        f"{result['file']}: peak {result['peak']}, largest step in the level {result['levelStep']} at {result['levelStepAtS']:.4f} s, "
        f"{result['overRamp']} times a 10 ms ramp's ({result['rampStep']})",
        f"allowed {result['allowedLevelStep']} ({result['within']:g} ramp steps and the noise's {result['noiseStep']}, "
        f"{result['noiseOverRamp']} ramp steps: a smaller step is not seen in this recording)",
        f"largest step between two samples {result['largestStep']} (the sine's {result['sineStep']}; feature 012's sweep check allows "
        f"{result['allowedStep']}: {'within' if result['largestStepAllowed'] else 'above'})",
        verdict,
    ])


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--tone", metavar="WAV", help="write the measurement project's sine to this file")
    parser.add_argument("--ramp", metavar="WAV", help="a recording of a fade over the whole clip")
    parser.add_argument("--step", metavar="WAV", help="a recording of a sudden change one beat after the clip's start")
    parser.add_argument("--zipper", metavar="WAV", help="a recording of the tone under a moving volume")
    parser.add_argument("--from-db", type=float, help="the level drawn at the clip's first sample, dB (--from-db=-inf for silence)")
    parser.add_argument("--to-db", type=float, help="the level drawn at the clip's end, dB")
    parser.add_argument("--bars", type=float, help="the fade's length, which is the clip's, in bars")
    parser.add_argument("--bpm", type=float, help="the tempo in quarter notes a minute")
    parser.add_argument("--signature", default="4/4", help="the time signature, n/d")
    parser.add_argument("--hz", type=float, default=float(TONE_HZ), help="the tone's frequency")
    parser.add_argument("--within", type=float, help="the bound: dB for --ramp (0.5), ms for --step (1.0), ramp steps for --zipper (1.0)")
    parser.add_argument("--late-within", type=float, help="how late or early a fade may be, ms (--ramp; without it the figure is printed and not held)")
    parser.add_argument("--json", action="store_true", help="print JSON only")
    args = parser.parse_args(argv)
    try:
        forms = [name for name in ("tone", "ramp", "step", "zipper") if getattr(args, name)]
        if len(forms) != 1:
            raise Unreadable("one of --tone, --ramp, --step and --zipper is needed")
        if args.tone:
            result = write_tone(args.tone)
        elif args.ramp:
            if args.from_db is None or args.to_db is None or args.bars is None or args.bpm is None:
                raise Unreadable("--ramp needs --from-db, --to-db, --bars and --bpm")
            result = ramp_report(args.ramp, read_wav(args.ramp), args.from_db, args.to_db, args.bars, args.bpm, args.signature, args.hz,
                                 0.5 if args.within is None else args.within, args.late_within)
        elif args.step:
            if args.bpm is None:
                raise Unreadable("--step needs --bpm")
            result = step_report(args.step, read_wav(args.step), args.bpm, args.hz, 1.0 if args.within is None else args.within)
        else:
            result = zipper_report(args.zipper, read_wav(args.zipper), args.hz, 1.0 if args.within is None else args.within)
    except Unreadable as error:
        if args.json:
            print(json.dumps({"error": str(error)}))
        else:
            print(f"error: {error}", file=sys.stderr)
        return 2
    print(json.dumps(result, indent=2) if args.json else describe(result))
    return 0 if result["ok"] else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
