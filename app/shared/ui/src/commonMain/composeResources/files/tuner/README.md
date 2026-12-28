# Tuner reference recordings

The sounds the tuner plays in By Ear mode, one file per string note. Written by `app/tools/make-tuner-sounds.py`;
edit that script, not this file.

All of them come from recordings that their authors dedicated to the public domain under
[CC0 1.0 Universal](https://creativecommons.org/publicdomain/zero/1.0/): they may be copied, changed and shipped,
commercially too, without permission or credit. The credit below is given all the same.

## Authors and sources

### Guitar

- **Pack:** Electric Guitar FSBS (clean), version 2026-08-07
- **Author:** The FreePats project
- **Page:** https://freepats.zenvoid.org/ElectricGuitar/clean-electric-guitar.html
- **Repository:** https://github.com/freepats/electric-guitar-FSBS-clean (commit `192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91`)
- **Licence:** CC0 1.0, [licence file](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/LICENSE.txt), read on 2026-12-28

### Cello

- **Pack:** Karoryfer x bigcat cello, version 1.001
- **Author:** Karoryfer Lecolds and bigcat instruments; cello played by Kamila Borowiak
- **Page:** https://shop.karoryfer.com/pages/free-karoryfer-x-bigcat-cello
- **Repository:** https://github.com/sfzinstruments/karoryfer-bigcat.cello (commit `6fd75fbfc1dbb3109bf26220ba1adea46188a18b`)
- **Licence:** CC0 1.0, [licence file](https://github.com/sfzinstruments/karoryfer-bigcat.cello/blob/6fd75fbfc1dbb3109bf26220ba1adea46188a18b/LICENSE), read on 2026-12-28

## What was changed

Each recording was mixed to mono, trimmed to its start, tuned to its note at A4 = 440 Hz, cut to 3 seconds, faded
and set to one loudness; the cello's bow strokes were also evened out. A note that the pack lacks, or holds in a
tone unlike its neighbours, was made from a neighbouring note, shifted by the semitones shown.

| File | Original recording | Shifted by |
|---|---|---|
| `guitar-A1.wav` | [E2_s1_02.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/E2_s1_02.flac) | -7 |
| `guitar-B1.wav` | [E2_s1_02.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/E2_s1_02.flac) | -5 |
| `guitar-D2.wav` | [E2_s1_02.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/E2_s1_02.flac) | -2 |
| `guitar-Dsharp2.wav` | [E2_s1_02.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/E2_s1_02.flac) | -1 |
| `guitar-E2.wav` | [E2_s1_02.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/E2_s1_02.flac) | none |
| `guitar-G2.wav` | [A2_s2_04.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/A2_s2_04.flac) | -2 |
| `guitar-Gsharp2.wav` | [A2_s2_04.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/A2_s2_04.flac) | -1 |
| `guitar-A2.wav` | [A2_s2_04.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/A2_s2_04.flac) | none |
| `guitar-C3.wav` | [C3_s2_03.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/C3_s2_03.flac) | none |
| `guitar-Csharp3.wav` | [D3_s3_04.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/D3_s3_04.flac) | -1 |
| `guitar-D3.wav` | [D3_s3_04.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/D3_s3_04.flac) | none |
| `guitar-F3.wav` | [G3_s4_02.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/G3_s4_02.flac) | -2 |
| `guitar-Fsharp3.wav` | [G3_s4_02.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/G3_s4_02.flac) | -1 |
| `guitar-G3.wav` | [G3_s4_02.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/G3_s4_02.flac) | none |
| `guitar-A3.wav` | [B3_s5_soft_02.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/B3_s5_soft_02.flac) | -2 |
| `guitar-Asharp3.wav` | [B3_s5_soft_02.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/B3_s5_soft_02.flac) | -1 |
| `guitar-B3.wav` | [B3_s5_soft_02.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/B3_s5_soft_02.flac) | none |
| `guitar-D4.wav` | [E4_s6_soft_01.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/E4_s6_soft_01.flac) | -2 |
| `guitar-Dsharp4.wav` | [E4_s6_soft_01.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/E4_s6_soft_01.flac) | -1 |
| `guitar-E4.wav` | [E4_s6_soft_01.flac](https://github.com/freepats/electric-guitar-FSBS-clean/blob/192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91/samples/bridge/E4_s6_soft_01.flac) | none |
| `cello-C2.wav` | [C1_mp_g.wav](https://github.com/sfzinstruments/karoryfer-bigcat.cello/blob/6fd75fbfc1dbb3109bf26220ba1adea46188a18b/Samples/sus/C1_mp_g.wav) | none |
| `cello-G2.wav` | [Gb1_mp_d.wav](https://github.com/sfzinstruments/karoryfer-bigcat.cello/blob/6fd75fbfc1dbb3109bf26220ba1adea46188a18b/Samples/sus/Gb1_mp_d.wav) | +1 |
| `cello-D3.wav` | [Eb2_mp_d.wav](https://github.com/sfzinstruments/karoryfer-bigcat.cello/blob/6fd75fbfc1dbb3109bf26220ba1adea46188a18b/Samples/sus/Eb2_mp_d.wav) | -1 |
| `cello-G3.wav` | [Gb2_mp_g.wav](https://github.com/sfzinstruments/karoryfer-bigcat.cello/blob/6fd75fbfc1dbb3109bf26220ba1adea46188a18b/Samples/sus/Gb2_mp_g.wav) | +1 |
| `cello-A3.wav` | [Gb2_mp_g.wav](https://github.com/sfzinstruments/karoryfer-bigcat.cello/blob/6fd75fbfc1dbb3109bf26220ba1adea46188a18b/Samples/sus/Gb2_mp_g.wav) | +3 |

The cello pack numbers its octaves one lower than the app does: its `C1` is the app's C2.

Checksums are in `app/tools/tuner/manifest.json`. Naming and format rules:
`specs/003-instrument-tuner/contracts/reference-sounds.md`.
