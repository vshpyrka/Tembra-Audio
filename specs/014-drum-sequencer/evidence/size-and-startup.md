# The download, and what a project without drums pays (feature 014, T161; spec SC-011, SC-012)

Measured on 2026-12-30. **Before** is `164227b0`, main's last commit before feature 014 merged (PR #60, 6fffe5fb).
**After** is main at `d30b5fc6`, whose app code is that of `2a3ca989` (PR #70). The interval also holds main's other
changes of 12-22 to 12-30, among them the tuner's 25 reference recordings and dependency updates, so only the kits' row is feature
014's alone.

## The download (SC-011: the kits add at most 3 MB)

**Met on both platforms: the 32 kit sounds add 1,808,422 bytes (1.81 MB).** They are stored uncompressed.

| | Before, bytes | After, bytes | Change |
|---|---|---|---|
| Android release APK, unsigned | 30,424,470 | 40,219,618 | +9,795,148 |
| of it, the drum kits | 0 | 1,808,422 | +1,808,422 |
| of it, the tuner's recordings (not this feature) | 0 | 7,202,490 | +7,202,490 |
| of it, everything else | 30,424,470 | 31,208,706 | +784,236 |
| iOS app in the archive, sum of its files | 60,367,183 | 71,903,609 | +11,536,426 |
| of it, the drum kits | 0 | 1,808,422 | +1,808,422 |
| of it, the tuner's recordings (not this feature) | 0 | 7,207,671 | +7,207,671 |
| of it, the app's binary | 38,463,920 | 40,887,736 | +2,423,816 |
| The iOS app zipped | 29,717,514 | 38,437,476 | +8,719,962 |

How the growth of the code splits between feature 014 and the rest was not measured.

- Android: `:androidApp:assembleRelease` through `gradle-run` (workflow `d6e5516fbd4757149298be03856dc7e0`, logs 0006 after, 0008
  before), entry sizes from the APKs' zip tables.
- iOS: `xcodebuild archive`, scheme `iosApp`, configuration Release, generic iOS device, Xcode 27.3 SDK, unsigned
  (`CODE_SIGNING_ALLOWED=NO`) and without the Firebase plist, from two clean clones. Unsigned and not thinned, so these are not the
  sizes the App Store would show.
- The "after" Android build ran the project's Crashlytics upload tasks, because this Mac holds `google-services.json`; the other three
  builds uploaded nothing.

## Startup (SC-012)

**No change that these rounds can show.** Pixel 6 Pro, Android 17, measurement builds of the same two commits with their baseline
profiles, 20 cold starts a round, in the order before, after, after, before (labels `014-sc012-before` and `014-sc012-after`,
2026-12-30, 14:46 to 16:35, not published).

| Round | First frame, median (min to max), ms | Fully drawn, median (min to max), ms |
|---|---|---|
| Before, `20261230T124653Z` | 254.2 (243.4 to 273.6) | 348.5 (333.3 to 405.9) |
| After, `20261230T125310Z` | 250.3 (237.7 to 262.2) | 349.9 (332.2 to 397.3) |
| After, `20261230T134309Z` | 253.3 (239.7 to 270.1) | 352.3 (333.7 to 372.1) |
| Before, `20261230T143404Z` | 258.1 (238.5 to 268.0) | 350.4 (331.4 to 397.6) |

Both "before" rounds are recorded as failed: their startup half finished with all 20 starts, and the figures above come from its
`benchmarkData.json`, but the timeline journey after it failed twice in each round with "the tempo pill reads 'null', not 160 BPM".
That is the old benchmark's way of reading the pill's label, which feature 014's commit 8eb9bc33 replaced (`Anchors.labelOf`), so
the memory baseline below runs today's benchmark APK against the old app. One phone; no iPhone was measured.

## Memory and frames of a project without drums (the `timeline` journey)

**No regression against the state before feature 014.** Same phone, 20 iterations a round, medians. The "before" app was driven by the
`d30b5fc6` benchmark APK, so both sides ran the same journey.

| Figure | After, `20261230T125310Z` | After, `20261230T134309Z` | Before, `20261230T164059Z` | After against before |
|---|---|---|---|---|
| Peak memory, KB | 178,414 | 174,238 | 173,468 | +2 % |
| Memory at the end, KB | 111,104 | 104,820 | 112,914 | -4 % |
| Frame time p50, ms | 8.69 | 8.71 | 8.73 | 0 % |
| Frame time p90, ms | 12.37 | 12.37 | 12.35 | 0 % |
| Frame time p99, ms | 21.00 | 21.42 | 21.48 | -1 % |
| The journey, s | 92.4 | 92.8 | 93.0 | 0 % |

The peak differs by 2.4 % between the two "after" rounds themselves, so the +2 % is within the spread.

- The pipeline's gate put ten figures above their limits in the "after" rounds and the same ten in the "before" round (p99 +43 to +47 %, the
  journey's duration +171 to +173 %, `engine.prime`, `playheadFrame`, `transport.play` and `transport.seek`), except that the size's excess was
  +47 % after and +12 % before. The gate compares with an older reference round, so those growths were there before feature 014. SC-012's own words
  ask for "within the gate": against that reference the timeline journey is not.
- Only the `startup` and `timeline` journeys were compared; the other earlier journeys were not.
- The "before" memory round is the third attempt. One was stopped by hand at 16 of 20 iterations; the next failed because the phone lay on its
  side and the app was sideways ("the tempo dialog did not close"); this one ran with the phone locked upright.
