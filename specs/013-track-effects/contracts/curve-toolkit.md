# Contract: the curve toolkit — curves, their measures, their motion and their drawing

The "separate logic that can draw such curves" the owner asked for. Two packages: the
mathematics in `:shared:core` (`audio.tembra.core.curve`, no Compose, no audio, no effects)
and the drawing, the handles and the glide in `:shared:ui` (`audio.tembra.ui.curve`). Every
curve, handle, reference line and small curve picture of the feature goes through them
(FR-039); the automation lanes of feature 014 are the next user. Spec FR-039 to FR-049; SC-004,
SC-009. Research R3, R4. Source for the methods: "A Primer on Bézier Curves" (Pomax), section
names in brackets.

## A. Mathematics (`core.curve`, one type per file, `internal` unless listed as the surface)

| Type | Shape | Rules |
|---|---|---|
| `SegmentKind` (enum) | `Line`, `Quad`, `Cubic` | one, two or three points after the segment's start |
| `Curve` (surface) | an immutable run of segments over two parallel arrays: `kinds: ByteArray`, `coords: FloatArray` (x, y pairs, the start point first); `segmentCount`, `kind(i)`, `x(point)`, `y(point)`, `isLeftToRight` | built only by `MutableCurve.toCurve()`; equality by content; never exposes its arrays |
| `MutableCurve` (surface) | the same arrays with a capacity, reused: `reset()`, `moveTo`, `lineTo`, `quadTo`, `cubicTo`, `set(other)`, `toCurve()` | the one scratch type of every per-frame path: no call below that takes an `into:` allocates |
| `CurvePoint` | `x: Float`, `y: Float` (a data class for tests and the gallery) | hot paths use `Float` pairs and `into:` arguments, never `CurvePoint` |
| `CurveBounds` | `left`, `top`, `right`, `bottom`, mutable, reused | |
| `CurveNearest` | `segment`, `t`, `x`, `y`, `distance`, mutable, reused | |
| `HandleLimit` | `box(left, top, right, bottom)`, `axis(horizontal or vertical)`, `between(minX, maxX)`, `snap(values: FloatArray, along)`; `fun apply(x, y, into)`; limits combine in the order given | pure; the caller states the limits (FR-040 i) |

### Abilities (FR-040), each a member of the type it concerns

| Ability | Member | Method |
|---|---|---|
| a. build from line, quadratic and cubic segments, each join smooth or a corner | `MutableCurve.lineTo/quadTo/cubicTo`; `MutableCurve.smoothJoin(at)` mirrors the incoming handle through the join | [The mathematics of Bézier curves; Forming poly-Bézier curves] |
| b. a smooth curve exactly through a row of points; never bulging past them when asked | `ThroughPoints.smooth(xs, ys, count, into)` (Catmull-Rom tangents converted to cubic segments) and `ThroughPoints.monotone(xs, ys, count, into)` (Fritsch–Carlson tangents, so a falling row stays falling) | [Bézier curves and Catmull-Rom curves] |
| c. the point at a fraction of a segment; the height at a horizontal position of a left-to-right curve | `Curve.pointAt(segment, t, into)` (de Casteljau); `Curve.yAt(x)` (the segment by binary search on its end points, then `t` by bisection on the monotone `x(t)`, 24 steps) | [de Casteljau's algorithm; Finding Y, given X] |
| d. split into two parts that are the same shape; the part between two positions | `Curve.split(segment, t, left, right)`; `Curve.slice(fromX, toX, into)`; `MutableCurve.slice(fromX, toX, into)`, the same part of a scratch curve, number for number, with no finished copy made (added 2026-11-24, T181: the lit part of the distortion's curve is cut each frame from the curve on screen, which in the middle of a glide exists as a scratch curve only) | [Splitting curves] |
| e. the bounding box; the direction at a point | `Curve.bounds(into)` (end points and the roots of the derivative: linear for a quadratic, the quadratic formula for a cubic); `Curve.directionAt(segment, t, into)` (the normalised derivative) | [Derivatives; Tangents and normals; Finding extremities; Bounding boxes] |
| f. the nearest point to a position | `Curve.nearest(x, y, into)`: the box as a fast reject, a coarse search over the straight pieces, then five-point refinement to an interval under 0.001 | [Projecting a point onto a Bézier curve] |
| g. straight pieces within a stated tolerance | `Curve.flatten(tolerance, into: MutableCurve)`: recursive halving until the control points lie within the tolerance of the chord (the primer's fixed step count has no error bound; the tolerance is this contract's) | [Simplified drawing] |
| h. the curve between two curves | `CurveMorph.prepare(from, to): CurveMorph` (allocates once per glide) and `CurveMorph.at(progress, into)` (allocates nothing) | below |
| i. move a point or a handle under limits; move a point lying on the curve | `MutableCurve.movePoint(point, x, y, limit)`; `MutableCurve.mould(segment, t, x, y)` (quadratic: the control point from the projection identity; cubic: both handles shifted by the primer's ratio) | [The projection identity; Molding a curve] |

### The curve between two curves (`CurveMorph`)

1. Both curves are raised to cubic segments (a line and a quadratic are exactly a cubic:
   [Lowering and elevating curve order]).
2. When both are left-to-right, each is split at the other's segment boundaries (`t` from
   `x` as in c), so the two have the same boundaries in `x`. Otherwise the curve with fewer
   segments has its longest segment halved until the counts match.
3. `at(progress)` interpolates every control point. For left-to-right curves the result is
   left-to-right at every progress, because both rows of `x` are increasing.
4. `at(0)` writes `from`'s raised form and `at(1)` writes `to`'s, bit for bit.

### Figures (FR-041), each a `commonTest` case run on the JVM and the simulator

| Claim | Test |
|---|---|
| a quarter circle from one cubic segment (handle length `4/3·tan(π/8)`) stays within 0.03 % of its radius (the primer's 0.027 %) | 1 000 fractions |
| split anywhere then joined equals the original within 10⁻⁴ of the curve's size | 200 random curves, 20 fractions each |
| a curve through given points passes within 10⁻⁴ of each; `monotone` never leaves the range of two neighbours | random rows of 3 to 64 points |
| `yAt(x)` agrees with `pointAt` within 10⁻⁴ | every left-to-right fixture |
| `flatten(tolerance)` never leaves the curve by more than the tolerance | tolerances 1, 0.25, 0.05 |
| `nearest` finds a point within 10⁻³ of the true nearest (brute force at 10 000 fractions) | 500 positions |
| `bounds` contains every point of the curve and touches it on each side within 10⁻⁴ | random curves |
| `CurveMorph.at(0)` and `at(1)` are exact; consecutive frames of a 60-frame glide never move a point by more than the largest end-to-end move divided by 20 | pairs with different segment counts and kinds |
| the same inputs give the same floats on both platforms within 10⁻⁴ | the fixtures' expected values are literals checked on the JVM and the simulator |
| no per-frame call allocates | a JVM test counts allocations over 10 000 calls of every `into:` member |

## B. Drawing, handles and the glide (`ui.curve`)

| Type | Shape | Rules |
|---|---|---|
| `PlotTransform` | maps the plot's unit square to pixels of a given size and padding, and back | a plain mutable holder updated in the draw scope; no allocation |
| `CurvePath` | `fun Curve.writeTo(path: Path, transform)` and the same for `MutableCurve`: `rewind()`, `moveTo`, `lineTo`, `quadraticTo`, `cubicTo` | the `Path` is `remember`ed by the caller and reused (`rewind` keeps its storage); the first use of `Path` in the app's common code |
| `CurveGlide` (class, one per plot) | `Animatable<Float>` progress, the prepared `CurveMorph`s of the plot's curves, the start and end positions of its points and bars, one scratch `MutableCurve` per curve; `suspend fun glideTo(frame)`, `fun snapTo(frame)`, `fun frame(): PlotFrame` read in the draw phase | a new target during a glide starts from the frame then on screen (FR-044); `snapTo` under reduce motion and for direct manipulation (FR-043, FR-048); the spec is `tween(motion.standardDuration, motion.standardEasing)` |
| `CurveHandle` (composable) | a 44 dp focusable box placed with `Modifier.offset { }` at a point of the frame; its own pointer input (touch slop in any direction, then drag), hover, focus ring, tooltip, readout bubble, keys and adjustable semantics | follows the knob's conventions (UI contract): a drag ends with `onSettled`, also when a held handle leaves composition, a key or wheel step with `onStepped`; consumes exactly the keys it handles, so the Timeline's keys never fire from inside a plot |

Every state that changes at frame rate (the glide's progress, a drag's position, the
compressor's readings) is read in `drawBehind`, `drawWithContent` or `offset { }`, never in a
composable body.

## C. The gallery (FR-042)

`DeveloperView.CurveGallery("curve-gallery")`, reached like the token preview (Android
`--es tembra.developer.view curve-gallery`, iOS `--tembra-developer-view=curve-gallery`,
debug builds only). Three panels: a free curve whose points and handles drag, with its
bounding box, the nearest point to the touch and its straight pieces at a slider's
tolerance; the five effect shapes driven by plain sliders, with no session and no engine; two
shapes and a progress slider for `CurveMorph`. Tag `devtools.curveGallery`.

## Tests (first)

`commonTest` (`core.curve`): `CurveBuildTest`, `CurvePointTest`, `CurveSplitTest`,
`CurveBoundsTest`, `CurveNearestTest`, `CurveFlattenTest`, `ThroughPointsTest`,
`CurveMorphTest`, `HandleLimitTest`, `CurveMouldTest`, `CurveAllocationTest` (JVM lane only).
`uiTest` (`ui.curve`): `CurvePathTest` (a path written twice has the same bounds; a pixel probe
on the stroke), `CurveGlideTest` (frozen clock: the middle frame lies between the two shapes,
a new target continues from it, reduce motion jumps), `CurveHandleTest` (drag in two
directions, a limit, keys, the semantics' adjust action, hover through an injected interaction
source), `CurveGalleryTest`.
