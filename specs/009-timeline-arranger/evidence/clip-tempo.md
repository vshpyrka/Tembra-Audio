# Clips follow the tempo: measurements (D2, 2026-12-04)

Contract: `../contracts/clip-tempo.md`.

## The sound (the engine's `StretchReader` on the demo's four loops, made at 124 BPM)

| Loop | At | Length | Level | Hits |
|---|---|---|---|---|
| drums | 160 | 24.000 s | -0.3 dB | 127 of 127, 95 % within 3.6 ms of their beat, attacks -0.8 dB |
| drums | 90 | 42.667 s | -0.3 dB | 127 of 127, 95 % within 4.4 ms, attacks -0.1 dB |
| bass, keys, pad | 160 and 90 | exact | within 0.2 dB | no gap |

Not judged by ear by the agent: that is the owner's check.

## The cost (Mac host, M-series; a debug app builds the stretcher with `-O2` too)

One stretched prime of a stereo clip 1.6 ms, steady playback 0.7 % of one core per stereo clip. A phone's figures come
from the labelled performance session after the merge (`engine.stretch`).

## A tempo drag while playing (five stereo clips, 5.3 ms blocks, the real streamer thread)

| The engine gets a tempo every | Silent |
|---|---|
| 16 ms (a drag, every step sent) | 55 % of the drag |
| 100 ms | 11 % |
| 250 ms | 6 % |

Hence one tempo once the dial rests (150 ms), one gap of about 16 ms.

## Seen in the app at 160 BPM

The demo's pad halves meet at bar 9 and the project is 24.00 s long: Pixel fold emulator (a project made before D2),
Android desktop emulator, iPhone 18 Pro simulator (`ScreenshotMatrix/testClipTempo`).

![The demo at 160 BPM](clip-tempo-160.jpg) ![Follow tempo in the overflow menu, off for the drums](clip-tempo-menu.jpg)
