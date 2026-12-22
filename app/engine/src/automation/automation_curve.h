// One curve as the engine holds it (feature 015; research R9; contracts/engine-c-abi-v13.md "Engine structures"): the
// header of the setting it belongs to (target, kind, effect, parameter, law, range) and its points, 24 bytes each, in
// order of place. It is built on a host thread by AutomationHost, which validates and allocates there, and never
// changes afterwards: the callback reads it through the table's pointer for as long as a table names it and for two
// rendered blocks more, and the host frees it after that. Nothing here runs a lock, and reading it allocates nothing.
#ifndef TEMBRA_AUTOMATION_AUTOMATION_CURVE_H
#define TEMBRA_AUTOMATION_AUTOMATION_CURVE_H

#include <cstdint>
#include <cstring>
#include <memory>

#include "tembra_engine.h"

namespace tembra::automation {

/** A point is the ABI's own struct: a place in beats, the value in the setter's unit, its travel, the bend that follows. */
using CurvePoint = tembra_automation_point;
static_assert(sizeof(CurvePoint) == 24, "a point is a double and four floats");

/** The bend of a straight stretch. */
inline constexpr float kStraight = 0.5f;

class AutomationCurve {
public:
    /** Host: copies [header] and its point_count points (at least one; the caller has validated them). */
    AutomationCurve(const tembra_automation_curve& header, const tembra_automation_point* points)
        : header_(header), points_(new CurvePoint[header.point_count == 0 ? 1 : header.point_count]) {
        if (header.point_count != 0) std::memcpy(points_.get(), points, static_cast<size_t>(header.point_count) * sizeof(CurvePoint));
    }

    AutomationCurve(const AutomationCurve&) = delete;
    AutomationCurve& operator=(const AutomationCurve&) = delete;
    AutomationCurve(AutomationCurve&&) = default;

    uint32_t target() const { return header_.target; }
    uint32_t kind() const { return header_.kind; }
    uint32_t effect() const { return header_.effect; }
    uint32_t param() const { return header_.param; }
    uint32_t law() const { return header_.law; }
    float low() const { return header_.low; }
    float high() const { return header_.high; }
    /** At least 1. */
    uint32_t count() const { return header_.point_count; }
    const CurvePoint* points() const { return points_.get(); }

private:
    tembra_automation_curve header_;
    std::unique_ptr<CurvePoint[]> points_;
};

}  // namespace tembra::automation

#endif  // TEMBRA_AUTOMATION_AUTOMATION_CURVE_H
