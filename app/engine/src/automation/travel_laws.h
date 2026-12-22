// The four laws of travel (feature 015; contracts/automation-sound-and-timing.md §2): how the travel of a control,
// 0 at one end of its way and 1 at the other, becomes the value of its setting. A curve moves through the travel, so
// a straight stretch sounds as the control moved at an even speed: a fade even in the fader's throw, a sweep even in
// octaves. The same four stand in Kotlin (core.automation) and in the oracle (tools/automation_oracle.py), and the
// fixtures hold the three together. Pure functions: one exponential at most, no table but the fader's five knots;
// safe on the callback.
#ifndef TEMBRA_AUTOMATION_TRAVEL_LAWS_H
#define TEMBRA_AUTOMATION_TRAVEL_LAWS_H

#include <cmath>
#include <cstdint>

#include "tembra_engine.h"

namespace tembra::automation {

/** The fader's taper (feature 012): straight lines in dB between these knots, silence below the last. */
struct FaderKnot {
    double travel;
    double db;
};
inline constexpr FaderKnot kFaderKnots[] = {{1.0, 6.0}, {0.7, 0.0}, {0.5, -12.0}, {0.2, -40.0}, {0.02, -60.0}};
inline constexpr uint32_t kFaderKnotCount = 5;
/** Below this travel the fader is silent. */
inline constexpr double kFaderSilentBelow = 0.02;

/** The fader's level in dB at [travel], which is at or above kFaderSilentBelow and at most 1. */
inline double faderDb(double travel) {
    if (travel >= kFaderKnots[0].travel) return kFaderKnots[0].db;
    for (uint32_t k = 1; k < kFaderKnotCount; ++k) {
        const FaderKnot& lower = kFaderKnots[k];
        if (travel >= lower.travel) {
            const FaderKnot& upper = kFaderKnots[k - 1];
            if (travel == lower.travel) return lower.db;
            return lower.db + (travel - lower.travel) / (upper.travel - lower.travel) * (upper.db - lower.db);
        }
    }
    return kFaderKnots[kFaderKnotCount - 1].db;
}

/**
 * The value at [travel], which is held inside 0 to 1. LINEAR, LOGARITHMIC and RATIO_CUBIC answer in the unit of [low]
 * and [high]; FADER reads neither and answers the linear gain of the taper's level, 10^(dB / 20), and 0 below the last
 * knot: the unit of the mixer's setter, which a volume curve replaces. A law the ABI does not know is refused by the
 * host before a curve exists; here it answers [low].
 */
inline float valueAt(uint32_t law, double travel, float low, float high) {
    const double u = travel < 0.0 ? 0.0 : travel > 1.0 ? 1.0 : travel;
    const double from = static_cast<double>(low);
    const double to = static_cast<double>(high);
    switch (law) {
        case TEMBRA_LAW_LINEAR:
            return static_cast<float>(from + u * (to - from));
        case TEMBRA_LAW_LOGARITHMIC:
            return static_cast<float>(from * std::pow(to / from, u));
        case TEMBRA_LAW_RATIO_CUBIC:
            return static_cast<float>(from + u * u * u * (to - from));
        case TEMBRA_LAW_FADER: {
            if (u < kFaderSilentBelow) return 0.0f;
            static constexpr double kNepersPerDb = 0.11512925464970228;  // ln(10) / 20
            return static_cast<float>(std::exp(faderDb(u) * kNepersPerDb));
        }
        default:
            return low;
    }
}

}  // namespace tembra::automation

#endif  // TEMBRA_AUTOMATION_TRAVEL_LAWS_H
