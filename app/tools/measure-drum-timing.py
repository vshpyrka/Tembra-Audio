#!/usr/bin/env python3
"""Measure a recorded drum pattern's timing (feature 014, contracts/drum-sounds-and-timing.md §7; T136).

Pattern form: reads a WAV of a repeating pattern, finds its onsets, matches them to the pattern's grid (the step places
of the signature, swing moving every second step), fits the recorder's clock to that grid as a straight line (the
slope, printed in parts per million, is the recorder's, not the app's) and reports the hits found and expected, the
missing and the extra ones, the largest residual in milliseconds, the first pass against the last and, step by step,
each step's time against the pattern's first hit, the table ``--compare`` holds two platforms to. The first onset is
taken as the pattern's first hit.

    tools/measure-drum-timing.py recording.wav --bpm 120 --signature 4/4 --steps "x...x...x...x..."
                                 [--bars 1] [--swing 0] [--passes N] [--with-click] [--tone 440]
                                 [--within 1.0] [--json]

``--steps`` holds every step of the pattern, a step a sixteenth note: ``.`` or ``-`` for none, any other character for
a hit; spaces and ``|`` are ignored, so ``"x...x...|x...x..."`` reads as two bars when ``--bars 2``.

``--with-click`` separates the kick (below 200 Hz) from the click (above 1.5 kHz) in one recording and holds each kick
against its click, which share the device's clock: the last pass must be no later against the click than the first
(SC-004). The filters' delay is the same in every pass, so it cancels in that difference.

``--tone`` measures a steady tone on an audio track at that frequency and reports every dip longer than 10 ms, each a
failure (SC-005). The tone must lie well below the hits, as the scenario arranges, so that it never reads as an onset.

    tools/measure-drum-timing.py --compare android.json ios.json [--within 1.0]

holds two ``--json`` results step by step: each step's time against the pattern's first hit (SC-004, 1 ms).

    tools/measure-drum-timing.py --taps taps.wav [--within 80] [--json]

pairs each finger tap a microphone at the screen picked up with the sound that follows it and reports the intervals
and how many lie within the bound; at least 95 in 100 must (SC-006).

Exit status 0 within the bound, 1 outside it, 2 for a file it cannot read or a pattern it cannot find. Standard
library only: a ten-minute recording takes about a minute.
"""
from __future__ import annotations

import argparse
import json
import math
import struct
import sys
import wave
from dataclasses import dataclass

RATE_FALLBACK = 48000
KICK_BELOW_HZ = 200.0
CLICK_ABOVE_HZ = 1500.0
DIP_FAILS_MS = 10.0
TAPS_SHARE = 0.95
PAIR_WITHIN_MS = 300.0


class Unreadable(Exception):
    """A file that cannot be read or a pattern that cannot be found: exit status 2."""


@dataclass
class Audio:
    rate: int
    samples: list[float]  # mono, −1…1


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
    if channels == 1:
        mono = [v / scale for v in values]
    else:
        mono = [sum(values[i:i + channels]) / channels / scale for i in range(0, len(values), channels)]
    return Audio(rate or RATE_FALLBACK, mono)


# --- Onsets ------------------------------------------------------------------------------------------------------------


def onsets(samples: list[float], rate: int, threshold: float, hold_ms: float = 5.0, release_ms: float = 20.0) -> list[int]:
    """The sample where each hit begins: the first whose level reaches [threshold] × the file's peak. A hit re-arms the
    search only once its envelope (a peak hold that falls with [release_ms]) is back below that gate and [hold_ms] has
    passed, so the cycles of a ringing drum never read as hits of their own."""
    peak = max((abs(s) for s in samples), default=0.0)
    if peak <= 0.0:
        return []
    gate = threshold * peak
    fall = math.exp(-1.0 / (rate * release_ms / 1000.0))
    hold = int(rate * hold_ms / 1000.0)
    found: list[int] = []
    envelope = 0.0
    armed = True
    last = -hold
    for index, sample in enumerate(samples):
        level = abs(sample)
        envelope = level if level > envelope else envelope * fall
        if armed:
            if level >= gate and index - last >= hold:
                found.append(index)
                last = index
                armed = False
                envelope = level
        elif envelope < gate and index - last >= hold:
            armed = True
    return found


def one_pole(samples: list[float], rate: int, hz: float, high: bool) -> list[float]:
    """A first-order low-pass (or the high-pass that is its complement) at [hz]."""
    a = math.exp(-2.0 * math.pi * hz / rate)
    out = [0.0] * len(samples)
    state = 0.0
    for index, sample in enumerate(samples):
        state = (1.0 - a) * sample + a * state
        out[index] = sample - state if high else state
    return out


def band(samples: list[float], rate: int, hz: float, high: bool) -> list[float]:
    """Two first-order sections in a row: 12 dB an octave, enough to keep a kick and a click apart."""
    return one_pole(one_pole(samples, rate, hz, high), rate, hz, high)


# --- The pattern's grid ------------------------------------------------------------------------------------------------


@dataclass(frozen=True)
class Hit:
    bar: int
    step: int
    beats: float  # from the pattern's start, in quarter-note beats


@dataclass(frozen=True)
class Pattern:
    hits: list[Hit]
    length_beats: float
    seconds_per_beat: float

    def seconds(self, hit: Hit) -> float:
        return hit.beats * self.seconds_per_beat

    @property
    def length_seconds(self) -> float:
        return self.length_beats * self.seconds_per_beat

    def places(self) -> list[float]:
        """Each hit's time from the pattern's first hit, in seconds."""
        first = self.seconds(self.hits[0])
        return [self.seconds(hit) - first for hit in self.hits]

    def smallest_gap(self) -> float:
        """The shortest time between two hits in a row, across the pattern's end too."""
        places = self.places()
        return min([b - a for a, b in zip(places, places[1:])] + [self.length_seconds - places[-1] + places[0]])


def parse_pattern(steps: str, signature: str, bars: int, swing: float, bpm: float) -> Pattern:
    try:
        top, bottom = (int(part) for part in signature.split("/"))
    except ValueError as error:
        raise Unreadable(f"the signature {signature!r} is not n/d") from error
    if top <= 0 or bottom not in (1, 2, 4, 8, 16):
        raise Unreadable(f"the signature {signature!r} is not one a pattern takes")
    steps_per_bar = top * 16 // bottom
    beats_per_bar = top * 4.0 / bottom
    beats_per_step = 0.25
    cells = [c for c in steps if c not in " |"]
    if len(cells) != steps_per_bar * bars:
        raise Unreadable(f"--steps holds {len(cells)} steps; {bars} bar(s) of {signature} hold {steps_per_bar * bars}")
    hits = []
    for index, cell in enumerate(cells):
        if cell in ".-":
            continue
        bar, step = divmod(index, steps_per_bar)
        swing_delay = swing / 100.0 * beats_per_step / 3.0 if step % 2 == 1 else 0.0
        hits.append(Hit(bar, step, bar * beats_per_bar + step * beats_per_step + swing_delay))
    if not hits:
        raise Unreadable("--steps holds no hit")
    return Pattern(hits, bars * beats_per_bar, 60.0 / bpm)


@dataclass
class Match:
    pass_index: int
    hit: Hit
    expected: float  # seconds from the anchor, on the nominal clock
    onset: float  # seconds from the anchor, on the recorder's clock


def match(pattern: Pattern, found: list[int], rate: int, passes: int | None) -> tuple[list[Match], int, int, int]:
    """Each expected hit with the onset nearest its place, the drift so far followed as it goes, so that a recorder's
    clock a hundred parts per million off still finds every hit of ten minutes. Returns the matches, the number of
    passes, the hits expected and the onsets left over."""
    if len(found) < 1:
        raise Unreadable("no onset above the threshold: no pattern found")
    anchor = found[0]
    times = [(index - anchor) / rate for index in found]
    places = pattern.places()
    tolerance = max(0.004, pattern.smallest_gap() / 2.0)
    # Passes given count every hit they hold; passes counted from the recording stop at its last onset.
    counted = passes is None
    if passes is None:
        passes = int((times[-1] + tolerance) // pattern.length_seconds) + 1
    end = times[-1] + tolerance
    matches: list[Match] = []
    used = [False] * len(times)
    expected_count = 0
    drift = 0.0
    cursor = 0
    for p in range(passes):
        for hit, place in zip(pattern.hits, places):
            expected = p * pattern.length_seconds + place
            if counted and expected > end:
                continue
            expected_count += 1
            target = expected + drift
            while cursor < len(times) and times[cursor] < target - tolerance:
                cursor += 1
            best = None
            probe = cursor
            while probe < len(times) and times[probe] <= target + tolerance:
                if not used[probe] and (best is None or abs(times[probe] - target) < abs(times[best] - target)):
                    best = probe
                probe += 1
            if best is not None:
                used[best] = True
                drift = times[best] - expected
                matches.append(Match(p, hit, expected, times[best]))
    if len(matches) < 1:
        raise Unreadable("no onset lies where the pattern puts a hit: no pattern found")
    return matches, passes, expected_count, used.count(False)


def fit(matches: list[Match]) -> tuple[float, float]:
    """The recorder's clock as onset = a + b × expected, by least squares."""
    n = len(matches)
    if n < 2:
        return matches[0].onset - matches[0].expected, 1.0
    mean_x = sum(m.expected for m in matches) / n
    mean_y = sum(m.onset for m in matches) / n
    sxx = sum((m.expected - mean_x) ** 2 for m in matches)
    if sxx <= 0.0:
        return mean_y - mean_x, 1.0
    slope = sum((m.expected - mean_x) * (m.onset - mean_y) for m in matches) / sxx
    return mean_y - slope * mean_x, slope


def mean(values: list[float]) -> float:
    return sum(values) / len(values) if values else 0.0


def pattern_timing(audio: Audio, args: argparse.Namespace, samples: list[float] | None = None) -> dict:
    pattern = parse_pattern(args.steps, args.signature, args.bars, args.swing, args.bpm)
    # No hit follows another sooner than 40 % of the pattern's smallest gap: a ringing drum, or one beating against a
    # tone, never reads twice, and a stray hit halfway between two steps is still found.
    hold_ms = max(5.0, 400.0 * pattern.smallest_gap())
    found = onsets(samples if samples is not None else audio.samples, audio.rate, args.threshold, hold_ms=hold_ms)
    matches, passes, expected, extra = match(pattern, found, audio.rate, args.passes)
    intercept, slope = fit(matches)
    residuals = [(m.onset - (intercept + slope * m.expected)) * 1000.0 for m in matches]
    raw = [(m.onset - m.expected) * 1000.0 for m in matches]
    first_pass = [r for r, m in zip(residuals, matches) if m.pass_index == 0]
    last_pass = [r for r, m in zip(residuals, matches) if m.pass_index == passes - 1]
    first_raw = [r for r, m in zip(raw, matches) if m.pass_index == 0]
    last_raw = [r for r, m in zip(raw, matches) if m.pass_index == passes - 1]
    by_step: dict[tuple[int, int], list[float]] = {}
    for r, m in zip(residuals, matches):
        by_step.setdefault((m.hit.bar, m.hit.step), []).append(r)
    origin = mean(by_step.get((pattern.hits[0].bar, pattern.hits[0].step), [0.0]))
    per_step = [
        {"bar": bar, "step": step, "meanMs": round(mean(values) - origin, 4), "count": len(values)}
        for (bar, step), values in sorted(by_step.items())
    ]
    largest = max((abs(r) for r in residuals), default=0.0)
    missing = expected - len(matches)
    result = {
        "mode": "pattern",
        "rate": audio.rate,
        "bpm": args.bpm,
        "signature": args.signature,
        "bars": args.bars,
        "swing": args.swing,
        "onsets": len(found),
        "passes": passes,
        "expected": expected,
        "found": len(matches),
        "missing": missing,
        "extra": extra,
        "clockPpm": round((slope - 1.0) * 1e6, 2),
        "maxResidualMs": round(largest, 4),
        "firstLastMs": round(mean(last_pass) - mean(first_pass), 4),
        "firstLastRawMs": round(mean(last_raw) - mean(first_raw), 4),
        "within": args.within,
        "perStep": per_step,
    }
    result["ok"] = missing == 0 and extra == 0 and largest <= args.within
    result["_matches"] = matches  # for the click's pairing; removed before printing
    result["_anchor"] = found[0]
    return result


def click_timing(audio: Audio, args: argparse.Namespace) -> dict:
    """The kicks below 200 Hz against the clicks above 1.5 kHz of the same recording."""
    kicks_band = band(audio.samples, audio.rate, KICK_BELOW_HZ, high=False)
    clicks_band = band(audio.samples, audio.rate, CLICK_ABOVE_HZ, high=True)
    result = pattern_timing(audio, args, kicks_band)
    matches: list[Match] = result["_matches"]
    clicks = onsets(clicks_band, audio.rate, args.threshold, hold_ms=0.4 * 60_000.0 / args.bpm)
    if not clicks:
        raise Unreadable("no click above 1.5 kHz was found")
    anchor = result["_anchor"]
    click_times = [(index - anchor) / audio.rate for index in clicks]
    half_beat = 30.0 / args.bpm
    offsets: list[tuple[int, float]] = []
    cursor = 0
    for m in matches:
        while cursor + 1 < len(click_times) and abs(click_times[cursor + 1] - m.onset) <= abs(click_times[cursor] - m.onset):
            cursor += 1
        if abs(click_times[cursor] - m.onset) <= half_beat:
            offsets.append((m.pass_index, (m.onset - click_times[cursor]) * 1000.0))
    if not offsets:
        raise Unreadable("no kick lies near a click")
    first = [o for p, o in offsets if p == 0]
    last = [o for p, o in offsets if p == result["passes"] - 1]
    later = mean(last) - mean(first)
    values = [o for _, o in offsets]
    result["click"] = {
        "kicks": len(matches),
        "clicks": len(clicks),
        "paired": len(offsets),
        "firstPassMs": round(mean(first), 4),
        "lastPassMs": round(mean(last), 4),
        "lastPassLaterMs": round(later, 4),
        "spreadMs": round(max(values) - min(values), 4),
    }
    result["ok"] = result["ok"] and later <= args.within
    return result


def tone_dips(audio: Audio, hz: float) -> dict:
    """The tone's level at [hz] by quadrature over two of its periods, centred; every stretch below half its median
    level longer than 10 ms is a dip."""
    rate = audio.rate
    samples = audio.samples
    width = max(4, round(2 * rate / hz))
    step = 2.0 * math.pi * hz / rate
    cos_sum = [0.0]
    sin_sum = [0.0]
    acc_c = acc_s = 0.0
    for index, sample in enumerate(samples):
        acc_c += sample * math.cos(step * index)
        acc_s += sample * math.sin(step * index)
        cos_sum.append(acc_c)
        sin_sum.append(acc_s)
    half = width // 2
    levels = []
    for centre in range(half, len(samples) - half):
        c = cos_sum[centre + half] - cos_sum[centre - half]
        s = sin_sum[centre + half] - sin_sum[centre - half]
        levels.append(2.0 * math.hypot(c, s) / (2 * half))
    if not levels:
        raise Unreadable("the recording is shorter than two periods of the tone")
    steady = sorted(levels)[len(levels) // 2]
    floor = steady / 2.0
    dips = []
    start = None
    for index, level in enumerate(levels + [steady]):
        if level < floor and start is None:
            start = index
        elif level >= floor and start is not None:
            ms = (index - start) / rate * 1000.0
            if ms > DIP_FAILS_MS:
                dips.append({"atMs": round((start + half) / rate * 1000.0, 2), "ms": round(ms, 2)})
            start = None
    return {"hz": hz, "level": round(steady, 5), "dips": dips}


def compare(first_path: str, second_path: str, within: float) -> dict:
    try:
        with open(first_path) as a, open(second_path) as b:
            first, second = json.load(a), json.load(b)
    except (OSError, ValueError) as error:
        raise Unreadable(str(error)) from error
    table_a = {(row["bar"], row["step"]): row["meanMs"] for row in first.get("perStep", [])}
    table_b = {(row["bar"], row["step"]): row["meanMs"] for row in second.get("perStep", [])}
    if not table_a or set(table_a) != set(table_b):
        raise Unreadable("the two results do not hold the same steps")
    rows = [
        {"bar": bar, "step": step, "a": table_a[(bar, step)], "b": table_b[(bar, step)],
         "differenceMs": round(abs(table_a[(bar, step)] - table_b[(bar, step)]), 4)}
        for bar, step in sorted(table_a)
    ]
    largest = max(row["differenceMs"] for row in rows)
    return {"mode": "compare", "within": within, "largestMs": largest, "perStep": rows, "ok": largest <= within}


def taps(audio: Audio, within: float, threshold: float) -> dict:
    found = onsets(audio.samples, audio.rate, threshold, hold_ms=5.0)
    pairs = []
    index = 0
    while index + 1 < len(found):
        interval = (found[index + 1] - found[index]) / audio.rate * 1000.0
        if interval <= PAIR_WITHIN_MS:
            pairs.append(interval)
            index += 2
        else:
            index += 1
    if not pairs:
        raise Unreadable("no tap is followed by a sound")
    count = sum(1 for interval in pairs if interval <= within)
    ordered = sorted(pairs)
    return {
        "mode": "taps",
        "within": within,
        "pairs": len(pairs),
        "withinCount": count,
        "meanMs": round(mean(pairs), 3),
        "medianMs": round(ordered[len(ordered) // 2], 3),
        "maxMs": round(ordered[-1], 3),
        "intervalsMs": [round(i, 3) for i in pairs],
        "ok": count >= math.ceil(TAPS_SHARE * len(pairs)),
    }


def describe(result: dict) -> str:
    mode = result["mode"]
    if mode == "compare":
        lines = [f"largest difference {result['largestMs']} ms (bound {result['within']} ms): {'OK' if result['ok'] else 'beyond the bound'}"]
        lines += [f"  bar {r['bar'] + 1} step {r['step'] + 1:2d}  {r['a']:+8.3f}  {r['b']:+8.3f}  {r['differenceMs']:7.3f} ms" for r in result["perStep"]]
        return "\n".join(lines)
    if mode == "taps":
        return (f"{result['pairs']} taps, {result['withinCount']} within {result['within']} ms; median {result['medianMs']} ms, "
                f"max {result['maxMs']} ms: {'OK' if result['ok'] else 'fewer than 95 in 100 within'}")
    lines = [
        f"{result['found']} of {result['expected']} hits over {result['passes']} passes; {result['missing']} missing, {result['extra']} extra",
        f"recorder's clock {result['clockPpm']:+.2f} ppm; largest residual {result['maxResidualMs']} ms (bound {result['within']} ms)",
        f"last pass against the first: {result['firstLastMs']:+.3f} ms fitted, {result['firstLastRawMs']:+.3f} ms on the nominal clock",
    ]
    if "click" in result:
        click = result["click"]
        lines.append(f"against the click: first pass {click['firstPassMs']:+.3f} ms, last {click['lastPassMs']:+.3f} ms, "
                     f"later by {click['lastPassLaterMs']:+.3f} ms ({click['paired']} kicks paired)")
    if "tone" in result:
        tone = result["tone"]
        lines.append(f"tone {tone['hz']} Hz: {len(tone['dips'])} dip(s) longer than {DIP_FAILS_MS:g} ms"
                     + "".join(f"; {d['ms']} ms at {d['atMs']} ms" for d in tone["dips"]))
    lines += [f"  bar {r['bar'] + 1} step {r['step'] + 1:2d}  {r['meanMs']:+8.3f} ms over {r['count']}" for r in result["perStep"]]
    lines.append("OK" if result["ok"] else "beyond the bound")
    return "\n".join(lines)


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("wav", nargs="?", help="the recording of a repeating pattern")
    parser.add_argument("--bpm", type=float, help="the tempo in quarter notes a minute")
    parser.add_argument("--signature", default="4/4", help="the time signature, n/d")
    parser.add_argument("--steps", help="every step of the pattern: '.' none, any other character a hit")
    parser.add_argument("--bars", type=int, default=1, help="the pattern's bars")
    parser.add_argument("--swing", type=float, default=0.0, help="the swing in percent")
    parser.add_argument("--passes", type=int, help="the passes recorded, when the last ones may lack hits")
    parser.add_argument("--with-click", action="store_true", help="hold the kick (below 200 Hz) against the click (above 1.5 kHz)")
    parser.add_argument("--tone", type=float, help="check a steady tone at this frequency for dips longer than 10 ms")
    parser.add_argument("--threshold", type=float, help="the onset gate as a share of the peak (0.3; taps 0.1)")
    parser.add_argument("--within", type=float, help="the bound in ms (1.0; taps 80)")
    parser.add_argument("--compare", nargs=2, metavar=("FIRST", "SECOND"), help="two --json results to hold step by step")
    parser.add_argument("--taps", metavar="WAV", help="a recording of taps at the screen and the sounds they make")
    parser.add_argument("--json", action="store_true", help="print JSON only")
    args = parser.parse_args(argv)
    try:
        if args.compare:
            result = compare(args.compare[0], args.compare[1], 1.0 if args.within is None else args.within)
        elif args.taps:
            result = taps(read_wav(args.taps), 80.0 if args.within is None else args.within, 0.1 if args.threshold is None else args.threshold)
        else:
            if not args.wav or args.bpm is None or not args.steps:
                raise Unreadable("a recording, --bpm and --steps are needed")
            if args.within is None:
                args.within = 1.0
            if args.threshold is None:
                args.threshold = 0.3
            audio = read_wav(args.wav)
            result = click_timing(audio, args) if args.with_click else pattern_timing(audio, args)
            result.pop("_matches", None)
            result.pop("_anchor", None)
            if args.tone is not None:
                result["tone"] = tone_dips(audio, args.tone)
                result["ok"] = result["ok"] and not result["tone"]["dips"]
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
