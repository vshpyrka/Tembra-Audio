# Contract: additions to the curve toolkit

FR-015 and SC-014 require that everything a lane draws and measures goes through feature 013's
curve toolkit, and that an ability the toolkit lacks is added to it, under its own rules, and never
built beside it. This contract lists the three additions and the rules they keep. It extends
`specs/013-track-effects/contracts/curve-toolkit.md`; nothing there changes. Research R3, R17, R22.

## 1. `Bend` (`:shared:core`, `audio.tembra.core.curve`)

One stretch between two points as a single quadratic segment, given by its control point in the
stretch's own unit square.

| Member | Meaning |
|---|---|
| `Bend(x: Float, y: Float)` | Both in 0…1 (`require`); `Bend.Straight` is `(0.5, 0.5)` |
| `at(p: Float): Float` | The fraction of the stretch's height at the fraction `p` of its length; `at(0) = 0`, `at(1) = 1`, never decreasing |
| `split(p: Float): Pair` of bends, and an allocation-free form `split(p, into: BendPair)` | The bends of the two parts; the two parts give `at`'s value at every place of the whole |
| `moulded(height: Float): Bend` | The bend whose middle (`p = 0.5`) lies at `height`, with `x` kept and `y` held in 0…1 |
| `handle: Float` | `at(0.5)`: where the lane draws the bend handle |
| `MutableCurve.bendTo(x, y, bend)` | Appends the stretch to a curve in any plane as one `quadTo`, so a lane's stretch is drawn by `CurvePath` like every other segment |

The formulas are in `automation-sound-and-timing.md` §1 and §3.

Tests (`commonTest`): `at` against `Curve.yAt` of the same segment built with `quadTo`, and `split`
against `Curve.split`, at 33 places and the eleven fixture bends, to 10⁻⁴; the generated fixtures;
monotony and the range for 1 000 random bends; `moulded` reaches its height where it can and stops
at the box where it cannot; `bendTo` then `flatten` equals `at`.

## 2. `ThinPoints` (`:shared:core`, `audio.tembra.core.curve`)

| Member | Meaning |
|---|---|
| `ThinPoints.within(xs: FloatArray, ys: FloatArray, count: Int, tolerance: Float, keep: BooleanArray): Int` | Marks in `keep` the points to keep and returns how many: the first and the last always; between two kept points no dropped point lies further than `tolerance`, measured along `y`, from the straight line that joins them |
| `ThinPoints.within(xs, ys, first: Int, last: Int, tolerance: Float, keep): Int` | The same for the points `first..last` alone, which are both kept; the marks outside them are left as they are. What the recorder thins one bar of a pass with (added while building T068, 2026-12-23) |
| `ThinPoints.atMost(xs, ys, first: Int, last: Int, tolerance: Float, most: Int, keep): Int` | `within(first..last)`, and while more than `most` points are kept, again with the tolerance doubled (spec SC-004 as clarified: where a bar's moves cannot be kept within the tolerance in `most` points, the count holds). No more than `most` are kept unless sudden changes alone are more; the doubling ends at the run's whole height, and at the largest tolerance there is when that height is no number (added while building T068, 2026-12-23) |

The method is Ramer, Douglas and Peucker's with a vertical distance; `ThinPoints` is a class whose
one instance keeps the explicit stack between calls, so it works on the caller's arrays and
allocates nothing after a run of that length has been thinned; one instance serves one thread at a
time. `xs` never decrease; two neighbours at one `x` (a sudden change) are both kept, and of three
or more at one `x` the first and the last, so no place keeps more than two points (the curve's own
rule, data-model.md §1.2) and no line is measured across a place.

Tests: the bound holds for 1 000 random walks; a straight run keeps two points; a sudden change
keeps both of its points; three or more at one place keep their first and their last; a steady
sweep with 1 % of noise keeps two; a sine of one period keeps at most twelve at 0.009; a run with
an endless height still ends.

## 3. `drawCurveHandle` (`:shared:ui`, `audio.tembra.ui.curve`)

`DrawScope.drawCurveHandle(centre: Offset, style: CurveHandleStyle, selected: Boolean, focused:
Boolean)`: the drawing of a handle, moved out of the `CurveHandle` composable, which now calls it.
A lane draws its selected, hovered and focused points and its bend handles with it, so a point in a
lane and a handle on an effect's plot are one drawing. `CurveHandle`'s behaviour, size and look do
not change; its tests stand.

A lane does not use the `CurveHandle` composable: a curve may hold 4 000 points, and a lane's rule
for a drag (only a selected point answers one, FR-021) is not a handle's (research R22; plan,
Complexity Tracking 1).

## 4. Rules the additions keep (013's)

| Rule | How |
|---|---|
| Core holds the mathematics, the UI module the drawing | `Bend` and `ThinPoints` in `core.curve` without a Compose import; `drawCurveHandle` in `ui.curve` |
| `Float` throughout, exact to 10⁻⁴ against the toolkit's own evaluation | The tests of §1 |
| No allocation per frame | `split(p, into)`, `ThinPoints`' own stack; `AutomationAllocationTest` and `CurveAllocationTest` (JVM) cover a lane frame and a drag frame |
| The gallery shows every ability | The developer view `curve-gallery` gains two pages: "Bend" (a stretch with its handle, split by a tap, both parts laid over the whole) and "Thinning" (a drawn stroke and its kept points at a tolerance set by a slider) |
| One implementation | The static check of `automation-ui.md` §3 over `ui.automation`: no path, hit test or interpolation outside the toolkit's calls |

## 5. What a lane uses that the toolkit already has

`MutableCurve` (`moveTo`, `lineTo`, `quadTo`, `set`), `CurvePath`, `PlotTransform` (beats and
travel to pixels), `Curve.nearest` (the line under a touch), `Curve.bounds`, `HandleLimit.between`
and `HandleLimit.snap` (inside `PointPlacement`'s tests as the reference), `ReadoutPlace`,
`CurveGlide` (a control gliding to its curve when automation goes on).
