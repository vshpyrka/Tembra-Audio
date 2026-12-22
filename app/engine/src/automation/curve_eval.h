// A curve's value at a place (feature 015; contracts/automation-sound-and-timing.md §1; contracts/engine-c-abi-v13.md,
// renderer rules 4, 5 and 8). The definition, which Kotlin (core.automation) and the oracle state too:
//
//   before the first point the first value, at or after the last point the last; otherwise i is the last point at or
//   before the place (of two at one place the later: a sudden change belongs to its place). At point i the value is
//   its stored number, and so it is on the whole stretch when the next point has the same value. Elsewhere, with p
//   the fraction of the stretch's length and (x, y) its bend,
//
//       t = p / (x + sqrt(x² + (1 − 2x)·p))      s = 2·(1 − t)·t·y + t²      u = uᵢ + (uᵢ₊₁ − uᵢ)·s
//
//   and the value is the law's at the travel u (travel_laws.h).
//
// A follower keeps a cursor per curve: the stretch the place was last in. Playback moves it forward a point or two at
// a time; after a jump of the place, or on a curve it has not read, it is found by halving, at most 12 steps for 4 000
// points. Nothing here loops for as long as a curve but that search. Pure functions over an immutable curve and the
// caller's cursor: one square root and at most one exponential a call, no allocation, lock or trace. Callback-safe.
#ifndef TEMBRA_AUTOMATION_CURVE_EVAL_H
#define TEMBRA_AUTOMATION_CURVE_EVAL_H

#include <cmath>
#include <cstdint>
#include <limits>

#include "automation/automation_curve.h"
#include "automation/travel_laws.h"

namespace tembra::automation {

/** Where a follower is in its curve. Callback-owned, one per curve followed. */
struct CurveCursor {
    uint32_t stretch = 0;  // the point that begins the stretch the place was last in (0 also before the first point)
    float written = 0.0f;  // the last value the follower wrote for this curve (its own; curve_eval does not read it)
    uint32_t steps = 0;    // the halvings the last look-up took: 0 while the place moves on, at most 12 after a jump
    uint32_t reserved = 0;
};
static_assert(sizeof(CurveCursor) == 16, "the stretch, the last value written, the search's count and a spare word");

/** The points a look-up walks forward before it searches, and the points movesIn and nextJump read ahead. */
inline constexpr uint32_t kLookAhead = 4;
/** nextJump's answer when no step has to end on the way. */
inline constexpr double kNoJump = std::numeric_limits<double>::infinity();

namespace detail {

/** The last index in [lo, hi] whose place is at or before [beats]; the caller knows that [lo]'s is. */
inline uint32_t search(const CurvePoint* points, uint32_t lo, uint32_t hi, double beats, uint32_t& steps) {
    while (lo < hi) {
        const uint32_t mid = lo + (hi - lo + 1) / 2;
        if (points[mid].beats <= beats) {
            lo = mid;
        } else {
            hi = mid - 1;
        }
        ++steps;
    }
    return lo;
}

/**
 * The last point at or before [beats] (the later of two at one place), or -1 before the first; the cursor follows.
 * Forward by up to kLookAhead points on foot, as playback moves; any other way by halving.
 */
inline int32_t locate(const AutomationCurve& curve, CurveCursor& cursor, double beats) {
    const CurvePoint* points = curve.points();
    const uint32_t count = curve.count();
    cursor.steps = 0;
    if (!(beats >= points[0].beats)) {
        cursor.stretch = 0;
        return -1;
    }
    uint32_t i = cursor.stretch < count ? cursor.stretch : 0;
    if (points[i].beats <= beats) {
        uint32_t walked = 0;
        while (i + 1 < count && points[i + 1].beats <= beats) {
            ++i;
            if (++walked == kLookAhead) {
                i = search(points, i, count - 1, beats, cursor.steps);
                break;
            }
        }
    } else {
        i = search(points, 0, i - 1, beats, cursor.steps);  // the first point is at or before the place, and i is not the first
    }
    cursor.stretch = i;
    return static_cast<int32_t>(i);
}

/** The value at [beats], which lies in the stretch that point [i] begins (see locate). */
inline float evaluate(const AutomationCurve& curve, int32_t i, double beats) {
    const CurvePoint* points = curve.points();
    if (i < 0) return points[0].value;
    const CurvePoint& here = points[i];
    if (static_cast<uint32_t>(i) + 1 >= curve.count() || beats == here.beats) return here.value;
    const CurvePoint& next = points[i + 1];
    if (here.value == next.value) return here.value;  // at rest: the stored number, whatever the bend
    const double p = (beats - here.beats) / (next.beats - here.beats);
    const double x = static_cast<double>(here.bend_x);
    const double y = static_cast<double>(here.bend_y);
    const double t = p / (x + std::sqrt(x * x + (1.0 - 2.0 * x) * p));
    const double s = 2.0 * (1.0 - t) * t * y + t * t;
    const double from = static_cast<double>(here.travel);
    const double travel = from + (static_cast<double>(next.travel) - from) * s;
    return valueAt(curve.law(), travel, curve.low(), curve.high());
}

}  // namespace detail

/** The curve's value at [beats]. */
inline float valueAt(const AutomationCurve& curve, CurveCursor& cursor, double beats) {
    return detail::evaluate(curve, detail::locate(curve, cursor, beats), beats);
}

/** The value just before [beats]: valueAt, except at a sudden change, where it is the earlier point's stored number. */
inline float valueBefore(const AutomationCurve& curve, CurveCursor& cursor, double beats) {
    const int32_t i = detail::locate(curve, cursor, beats);
    const CurvePoint* points = curve.points();
    if (i > 0 && points[i].beats == beats && points[i - 1].beats == beats) return points[i - 1].value;
    return detail::evaluate(curve, i, beats);
}

/**
 * Rule 5: false when the curve has one value at every place from [from] to [to] (before the first point, after the
 * last, on a stretch between equal values), true otherwise. It reads at most kLookAhead points that lie on the way and
 * says "moves" when there are more: a follower that moves is only stepped, never wrong.
 */
inline bool movesIn(const AutomationCurve& curve, CurveCursor& cursor, double from, double to) {
    const CurvePoint* points = curve.points();
    const int32_t count = static_cast<int32_t>(curve.count());
    int32_t at = detail::locate(curve, cursor, from);
    double since = from;  // from where on the way the stretch after point [at] holds
    for (uint32_t read = 0; read <= kLookAhead; ++read) {
        const int32_t next = at + 1;
        if (next >= count) return false;                  // after the last point
        const bool reached = points[next].beats <= to;    // the next point lies on the way
        // The stretch from [at] to [next] changes its value: the way goes into it, or to the sudden change at its end.
        if (at >= 0 && points[next].value != points[at].value) return reached || to > since;
        if (!reached) return false;                       // the lead-in, or a stretch between equal values, to the end of the way
        at = next;
        since = points[next].beats;
    }
    return true;
}

/**
 * Rule 8: the place of the first sudden change after [from] and not beyond [to] (two points at one place with two
 * values), where a step ends so that the change begins on its frame; kNoJump when there is none. It reads at most
 * kLookAhead points: where more lie on the way it answers the place of the last one it read, the step ends there
 * without a change, and the next step looks on. So no step's work grows with a curve's length.
 */
inline double nextJump(const AutomationCurve& curve, CurveCursor& cursor, double from, double to) {
    const CurvePoint* points = curve.points();
    const uint32_t count = curve.count();
    const int32_t at = detail::locate(curve, cursor, from);
    uint32_t next = static_cast<uint32_t>(at + 1);
    for (uint32_t read = 0; next < count && points[next].beats <= to; ++read, ++next) {
        if (next + 1 < count && points[next + 1].beats == points[next].beats && points[next + 1].value != points[next].value) return points[next].beats;
        if (read + 1 == kLookAhead) return points[next].beats > from ? points[next].beats : kNoJump;
    }
    return kNoJump;
}

}  // namespace tembra::automation

#endif  // TEMBRA_AUTOMATION_CURVE_EVAL_H
