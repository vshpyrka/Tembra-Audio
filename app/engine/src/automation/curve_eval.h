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
//
// A follower reads a curve at a frame with valueAtFrame, never by dividing the frame itself: a point that lies on a
// frame belongs to that frame, and the division can come out one step of a double before the point (frame 72 000 at
// 130 BPM is beat 3.25 to the last bit, and 72 000 over the frames of a beat is a hair less).
#ifndef TEMBRA_AUTOMATION_CURVE_EVAL_H
#define TEMBRA_AUTOMATION_CURVE_EVAL_H

#include <cmath>
#include <cstdint>
#include <limits>

#include "automation/automation_curve.h"
#include "automation/span.h"
#include "automation/travel_laws.h"

namespace tembra::automation {

/** A cursor that has written nothing of its curve yet (lateChanges): the next value written is where it begins. */
inline constexpr uint32_t kUnseen = UINT32_MAX;

/** Where a follower is in its curve. Callback-owned, one per curve followed. */
struct CurveCursor {
    uint32_t stretch = 0;    // the point that begins the stretch the place was last in (0 also before the first point)
    float written = 0.0f;    // the last value the follower wrote for this curve (its own; curve_eval does not read it)
    uint32_t steps = 0;      // the halvings the last look-up took: 0 while the place moves on, at most 12 after a jump
    uint32_t seen = kUnseen; // the point whose stretch the last value written was from (lateChanges), or kUnseen
};
static_assert(sizeof(CurveCursor) == 16, "the stretch, the last value written, the search's count and the stretch last written");

/** The points a look-up walks forward before it searches, and the points movesIn, nextJump and lateChanges read. */
inline constexpr uint32_t kLookAhead = 4;
/** Rule 13: a sudden change first written more than this many frames after its place is late (1 ms at 48 kHz). */
inline constexpr double kLateFrames = 48.0;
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

/**
 * The curve's value at the frame [frame], whose place is frame / framesPerBeat (rule 3). The stretch is found with the
 * slack that movesIn's and nextJump's ways have (edgeOf), so a point that lies on the frame is found there whatever
 * the division rounded, and the value is then the point's own: a sudden change on a frame is in force on that frame
 * (rule 8), at every tempo. Where no point lies within that millionth of a frame it is valueAt of the frame's place,
 * to the bit.
 */
inline float valueAtFrame(const AutomationCurve& curve, CurveCursor& cursor, int64_t frame, double framesPerBeat) {
    const int32_t i = detail::locate(curve, cursor, edgeOf(frame, framesPerBeat));
    double beats = placeOf(frame, framesPerBeat);
    if (i >= 0 && curve.points()[i].beats > beats) beats = curve.points()[i].beats;
    return detail::evaluate(curve, i, beats);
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

/**
 * The point whose stretch the value that valueBefore just gave at [beats] is from: the cursor's, or at a sudden change
 * the point before it, whose value it was.
 */
inline uint32_t stretchBefore(const AutomationCurve& curve, const CurveCursor& cursor, double beats) {
    const CurvePoint* points = curve.points();
    const uint32_t i = cursor.stretch;
    return i > 0 && points[i].beats == beats && points[i - 1].beats == beats ? i - 1 : i;
}

/**
 * Rule 13, where a follower writes a value it has just read from the curve, for the sample at [frame]: the sudden
 * changes (two points at one place with two values) that lie between the stretch it wrote last and the stretch of this
 * value are written here for the first time, and the answer is how many of them have their place more than
 * kLateFrames before [frame]. [now] is the point whose stretch the value is from: the cursor's, or stretchBefore's
 * where the value is the one before a sudden change. The cursor keeps it, and never goes back.
 *
 * A cursor that is new, or that its follower told to begin again (kUnseen: another entry, a jump of the place, a
 * follower that slept), only takes its place: what lies behind it then was never this follower's to write, so a table
 * that arrives with a sudden change behind the playhead, a seek and a wake count nothing. A place before zero has no
 * frame (rule 3): it is measured from frame 0, where the playhead meets it.
 *
 * One comparison where nothing was passed, which is every write but those that cross a point. It reads at most
 * kLookAhead points, the oldest it passed, and so the ones furthest behind: where a follower passed more in one write
 * the count is at least right, and no write's work grows with a curve's length (rule 14).
 */
inline uint32_t lateChanges(const AutomationCurve& curve, CurveCursor& cursor, uint32_t now, int64_t frame, double framesPerBeat) {
    const uint32_t seen = cursor.seen;
    if (seen == kUnseen) {
        cursor.seen = now;
        return 0;
    }
    if (now <= seen) return 0;
    cursor.seen = now;
    const CurvePoint* points = curve.points();
    const uint32_t last = now - seen > kLookAhead ? seen + kLookAhead : now;
    uint32_t late = 0;
    for (uint32_t k = seen + 1; k <= last; ++k) {
        if (points[k].beats != points[k - 1].beats || points[k].value == points[k - 1].value) continue;
        const double place = points[k].beats * framesPerBeat;
        if (static_cast<double>(frame) - (place > 0.0 ? place : 0.0) > kLateFrames) ++late;
    }
    return late;
}

}  // namespace tembra::automation

#endif  // TEMBRA_AUTOMATION_CURVE_EVAL_H
