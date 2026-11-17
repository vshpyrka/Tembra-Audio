# Feature 013, second implementation: targets, runs and screenshots

This branch (`013-track-effects-fable`) implements feature 013 a second time, from the specification alone, to
compare with the first implementation on `013-track-effects`. Nothing of that implementation was read or reused.

## Base (T001)

- Base commit: `9b5b3a1b` (the specification, plan and tasks merged with `main` at `bc8b7daa`; no implementation),
  plus the four contracts as amended up to 2026-11-16 (`73ccf122`).
- `origin/main`, fetched on 2026-11-17, holds no commit the base lacks; nothing was merged in.
- Baseline on 2026-11-17, before any code: `./gradlew engineHostTest checkAndroidHost --warning-mode all` green
  (292 Catch2 cases; the JVM lane) through `gradle-run`.

## Targets on 2026-11-17

| Target | How it is attached | Use in this run |
|---|---|---|
| iPhone 14 (iOS 27, `00008110-001049660E3A401E`) | USB, paired | the build under comparison is installed here |
| Pixel 6 Pro (`19021FDEE001AH`) | USB | **not touched**: it carries the first implementation for the owner's side-by-side comparison |
| Pixel 7 Pro (`127.0.0.1:7102`) | tunnel | available |
| Pixel Tablet (`127.0.0.1:7103`) | tunnel | available |
| OPPO CPH2239 (`127.0.0.1:7104`) | tunnel | available |
| Redmi Note 5 (`127.0.0.1:7105`) | tunnel | available |
| `127.0.0.1:7101` | tunnel | offline |
| iPhone 18 Pro, iPad Pro 13-inch (M5), iPhone Duo | simulators, shut down | booted when a lane needs them |
| `Pixel_9_Pro_Fold`, `Tembra_Desktop_API34`, `Tembra_Desktop_API37` | AVDs, not running | started when a lane needs them; no emulator is created |

The Android device lane of this run uses an emulator or a tunnelled phone instead of the Pixel 6 Pro, for the reason
in the table.
