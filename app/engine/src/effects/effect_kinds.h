// The settings of the five effect kinds as the ABI and the settings block see them (feature 013; contracts/effect-dsp.md
// "Settings: stored value, range, default, parameter index"): for each kind how many values it has and, per index, the
// range a setter clamps to and the default a create fills in. Choices travel as whole numbers in a float (0, 1, 2 ...).
// Header-only tables; safe on any thread.
#ifndef TEMBRA_EFFECTS_EFFECT_KINDS_H
#define TEMBRA_EFFECTS_EFFECT_KINDS_H

#include <cstdint>

#include "tembra_engine.h"

namespace tembra::fx {

constexpr uint32_t kMaxParams = TEMBRA_EFFECT_MAX_PARAMS;

/** The parameter indices, named. */
namespace distortion {
enum Param : uint32_t { kCharacter = 0, kDrive = 1, kToneHz = 2, kMix = 3, kOutputDb = 4, kCount = 5 };
enum Character : uint32_t { kTube = 0, kTape = 1, kClip = 2 };
}  // namespace distortion

namespace eq {
constexpr uint32_t kBands = 4;
constexpr uint32_t kPerBand = 6;
/** Band b's setting n is at index kPerBand * b + n. */
enum BandParam : uint32_t { kOn = 0, kType = 1, kFrequencyHz = 2, kGainDb = 3, kWidth = 4, kSlope = 5 };
enum BandType : uint32_t { kLowCut = 0, kLowShelf = 1, kBell = 2, kNotch = 3, kHighShelf = 4, kHighCut = 5 };
enum Slope : uint32_t { kDb12 = 0, kDb24 = 1 };
constexpr uint32_t kCount = kBands * kPerBand;
}  // namespace eq

namespace compressor {
enum Param : uint32_t { kThresholdDb = 0, kRatio = 1, kAttackMs = 2, kReleaseMs = 3, kKneeDb = 4, kMakeupDb = 5, kCount = 6 };
}  // namespace compressor

namespace reverb {
enum Param : uint32_t { kDecaySeconds = 0, kPreDelayMs = 1, kDamping = 2, kMix = 3, kCount = 4 };
}  // namespace reverb

namespace delay {
/** kTimeBeats is the note value in the project's beats (Kotlin's NoteValue.beatsOf); the engine multiplies by its frames per beat. */
enum Param : uint32_t { kSync = 0, kTimeMs = 1, kTimeBeats = 2, kFeedback = 3, kDamping = 4, kPingPong = 5, kMix = 6, kCount = 7 };
/** A half note where the signature counts eighths is four beats: the longest note value in beats. */
constexpr float kMaxBeats = 4.0f;
/** The shortest: a triplet sixteenth where the signature counts quarters, 1/6 of a beat. */
constexpr float kMinBeats = 1.0f / 6.0f;
/** The lines hold 6.2 s: the longest case is a half note at 40 BPM in a signature of eighths, 6 s. */
constexpr double kLineSeconds = 6.2;
}  // namespace delay

struct ParamRange {
    float min;
    float max;
    float fallback;  // the default
};

/** How many settings [kind] has; 0 for an unknown kind. */
constexpr uint32_t paramCount(uint32_t kind) {
    switch (kind) {
        case TEMBRA_EFFECT_DISTORTION: return distortion::kCount;
        case TEMBRA_EFFECT_EQ: return eq::kCount;
        case TEMBRA_EFFECT_COMPRESSOR: return compressor::kCount;
        case TEMBRA_EFFECT_REVERB: return reverb::kCount;
        case TEMBRA_EFFECT_DELAY: return delay::kCount;
        default: return 0;
    }
}

/** The range and default of setting [index] of [kind]; {0, 0, 0} beyond the kind's settings. */
constexpr ParamRange paramRange(uint32_t kind, uint32_t index) {
    switch (kind) {
        case TEMBRA_EFFECT_DISTORTION:
            switch (index) {
                case distortion::kCharacter: return {0.0f, 2.0f, 0.0f};
                case distortion::kDrive: return {0.0f, 1.0f, 0.35f};
                case distortion::kToneHz: return {500.0f, 20000.0f, 8000.0f};
                case distortion::kMix: return {0.0f, 1.0f, 1.0f};
                case distortion::kOutputDb: return {-24.0f, 12.0f, 0.0f};
                default: return {0.0f, 0.0f, 0.0f};
            }
        case TEMBRA_EFFECT_EQ: {
            if (index >= eq::kCount) return {0.0f, 0.0f, 0.0f};
            const uint32_t band = index / eq::kPerBand;
            switch (index % eq::kPerBand) {
                case eq::kOn: return {0.0f, 1.0f, 1.0f};
                case eq::kType:
                    return {0.0f, 5.0f, band == 0 ? static_cast<float>(eq::kLowShelf) : band == 3 ? static_cast<float>(eq::kHighShelf) : static_cast<float>(eq::kBell)};
                case eq::kFrequencyHz: return {20.0f, 20000.0f, band == 0 ? 100.0f : band == 1 ? 400.0f : band == 2 ? 2500.0f : 8000.0f};
                case eq::kGainDb: return {-18.0f, 18.0f, 0.0f};
                case eq::kWidth: return {0.3f, 12.0f, 1.0f};
                default: return {0.0f, 1.0f, 0.0f};  // slope
            }
        }
        case TEMBRA_EFFECT_COMPRESSOR:
            switch (index) {
                case compressor::kThresholdDb: return {-60.0f, 0.0f, -18.0f};
                case compressor::kRatio: return {1.0f, 20.0f, 4.0f};
                case compressor::kAttackMs: return {0.1f, 200.0f, 10.0f};
                case compressor::kReleaseMs: return {10.0f, 2000.0f, 150.0f};
                case compressor::kKneeDb: return {0.0f, 24.0f, 6.0f};
                case compressor::kMakeupDb: return {0.0f, 24.0f, 0.0f};
                default: return {0.0f, 0.0f, 0.0f};
            }
        case TEMBRA_EFFECT_REVERB:
            switch (index) {
                case reverb::kDecaySeconds: return {0.2f, 10.0f, 1.8f};
                case reverb::kPreDelayMs: return {0.0f, 200.0f, 20.0f};
                case reverb::kDamping: return {0.0f, 1.0f, 0.4f};
                case reverb::kMix: return {0.0f, 1.0f, 0.25f};
                default: return {0.0f, 0.0f, 0.0f};
            }
        case TEMBRA_EFFECT_DELAY:
            switch (index) {
                case delay::kSync: return {0.0f, 1.0f, 1.0f};
                case delay::kTimeMs: return {1.0f, 2000.0f, 350.0f};
                case delay::kTimeBeats: return {delay::kMinBeats, delay::kMaxBeats, 1.0f};
                case delay::kFeedback: return {0.0f, 0.95f, 0.35f};
                case delay::kDamping: return {0.0f, 1.0f, 0.3f};
                case delay::kPingPong: return {0.0f, 1.0f, 0.0f};
                case delay::kMix: return {0.0f, 1.0f, 0.3f};
                default: return {0.0f, 0.0f, 0.0f};
            }
        default: return {0.0f, 0.0f, 0.0f};
    }
}

/** [value] inside the range of setting [index] of [kind]. The caller has refused a value that is not a number. */
constexpr float clampParam(uint32_t kind, uint32_t index, float value) {
    const ParamRange range = paramRange(kind, index);
    return value < range.min ? range.min : value > range.max ? range.max : value;
}

/** A choice sent as a float (0, 1, 2 ...) as its whole number, never above [last]. */
constexpr uint32_t choiceOf(float value, uint32_t last) {
    const uint32_t rounded = value <= 0.0f ? 0u : static_cast<uint32_t>(value + 0.5f);
    return rounded > last ? last : rounded;
}

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_EFFECT_KINDS_H
