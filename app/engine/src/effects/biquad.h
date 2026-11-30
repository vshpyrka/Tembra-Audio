// The effects' second-order filter (feature 013, T046; contracts/effect-dsp.md "Parametric EQ"; research R8): the
// coefficients of the Audio EQ Cookbook (R. Bristow-Johnson) for the six band types of the equaliser, and a stereo
// section in transposed direct form II with its state in double precision (single precision loses accuracy below
// 100 Hz at 48 kHz). The same formulas, in the same order, are tools/effects_oracle.py's and the plot's in Kotlin.
//
// A change of coefficients is a straight path: interpolateTo(target, frames) moves each of the five numbers by an
// equal step per frame and lands on the target exactly. A straight path between two stable filters is stable all the
// way, because the stable (a1, a2) form a convex set (the triangle |a2| < 1, |a1| < 1 + a2), and transposed direct
// form II keeps the output continuous while the numbers move.
//
// Header-only. The factories call sin, cos, pow and sqrt and nothing else: an effect may call them from the audio
// callback at control rate. Everything else is a handful of multiplications. No allocation anywhere.
#ifndef TEMBRA_EFFECTS_BIQUAD_H
#define TEMBRA_EFFECTS_BIQUAD_H

#include <cmath>
#include <cstdint>

#include "effects/effect_kinds.h"

namespace tembra::fx {

/** The Q of a cut's Butterworth sections, to the contract's four decimals: one section at 12 dB/oct, two at 24. */
constexpr double kCutQ12dB = 0.7071;
constexpr double kCutQ24dB[2] = {0.5412, 1.3066};
/** The cookbook's shelf slope S: the steepest shelf that does not overshoot. */
constexpr double kShelfSlope = 1.0;

/** y[n] = b0·x[n] + b1·x[n−1] + b2·x[n−2] − a1·y[n−1] − a2·y[n−2]: the cookbook's six numbers divided by its a0. */
struct BiquadCoefficients {
    double b0 = 1.0;
    double b1 = 0.0;
    double b2 = 0.0;
    double a1 = 0.0;
    double a2 = 0.0;

    /** The cookbook's LPF: a section of a High cut, and the distortion's Tone. */
    static BiquadCoefficients lowPass(double hz, double q, double rate) {
        const Angle w(hz, rate);
        const double alpha = w.sine / (2.0 * q);
        return normalised((1.0 - w.cosine) / 2.0, 1.0 - w.cosine, (1.0 - w.cosine) / 2.0, 1.0 + alpha, -2.0 * w.cosine,
                          1.0 - alpha);
    }

    /** The cookbook's HPF: a section of a Low cut. */
    static BiquadCoefficients highPass(double hz, double q, double rate) {
        const Angle w(hz, rate);
        const double alpha = w.sine / (2.0 * q);
        return normalised((1.0 + w.cosine) / 2.0, -(1.0 + w.cosine), (1.0 + w.cosine) / 2.0, 1.0 + alpha,
                          -2.0 * w.cosine, 1.0 - alpha);
    }

    /** The cookbook's notch. */
    static BiquadCoefficients notch(double hz, double q, double rate) {
        const Angle w(hz, rate);
        const double alpha = w.sine / (2.0 * q);
        return normalised(1.0, -2.0 * w.cosine, 1.0, 1.0 + alpha, -2.0 * w.cosine, 1.0 - alpha);
    }

    /** The cookbook's peaking EQ: the Bell. At 0 dB its numerator equals its denominator. */
    static BiquadCoefficients peaking(double hz, double gainDb, double q, double rate) {
        const double a = std::pow(10.0, gainDb / 40.0);
        const Angle w(hz, rate);
        const double alpha = w.sine / (2.0 * q);
        return normalised(1.0 + alpha * a, -2.0 * w.cosine, 1.0 - alpha * a, 1.0 + alpha / a, -2.0 * w.cosine,
                          1.0 - alpha / a);
    }

    /** The cookbook's low shelf at shelf slope 1. */
    static BiquadCoefficients lowShelf(double hz, double gainDb, double rate) {
        const double a = std::pow(10.0, gainDb / 40.0);
        const Angle w(hz, rate);
        const double beta = 2.0 * std::sqrt(a) * shelfAlpha(a, w.sine);
        return normalised(a * ((a + 1.0) - (a - 1.0) * w.cosine + beta), 2.0 * a * ((a - 1.0) - (a + 1.0) * w.cosine),
                          a * ((a + 1.0) - (a - 1.0) * w.cosine - beta), (a + 1.0) + (a - 1.0) * w.cosine + beta,
                          -2.0 * ((a - 1.0) + (a + 1.0) * w.cosine), (a + 1.0) + (a - 1.0) * w.cosine - beta);
    }

    /**
     * The cookbook's high shelf at shelf slope [slope]: 1 for the equaliser's band, the steepest that does not
     * overshoot. The reverb's absorption asks for a little more (ReverbEffect, T174), which is only defined while
     * (A + 1/A)·(1/slope − 1) + 2 > 0, A = 10^(gainDb/40): the caller keeps the gain inside that.
     */
    static BiquadCoefficients highShelf(double hz, double gainDb, double rate, double slope = kShelfSlope) {
        const double a = std::pow(10.0, gainDb / 40.0);
        const Angle w(hz, rate);
        const double beta = 2.0 * std::sqrt(a) * shelfAlpha(a, w.sine, slope);
        return normalised(a * ((a + 1.0) + (a - 1.0) * w.cosine + beta), -2.0 * a * ((a - 1.0) + (a + 1.0) * w.cosine),
                          a * ((a + 1.0) + (a - 1.0) * w.cosine - beta), (a + 1.0) - (a - 1.0) * w.cosine + beta,
                          2.0 * ((a - 1.0) - (a + 1.0) * w.cosine), (a + 1.0) - (a - 1.0) * w.cosine - beta);
    }

    /** True when both poles are inside the unit circle: the triangle |a2| < 1, |a1| < 1 + a2. */
    bool stable() const { return std::fabs(a2) < 1.0 && std::fabs(a1) < 1.0 + a2; }

    /** The larger magnitude of the two poles: how slowly the filter's own ring dies (r per frame). */
    double poleRadius() const {
        const double discriminant = a1 * a1 - 4.0 * a2;
        if (discriminant < 0.0) return std::sqrt(a2);  // a complex pair: both at √a2
        return (std::fabs(a1) + std::sqrt(discriminant)) / 2.0;
    }

private:
    /** w0 = 2π·hz / rate, as its sine and cosine. */
    struct Angle {
        double sine;
        double cosine;
        Angle(double hz, double rate) {
            const double w0 = 2.0 * 3.14159265358979323846 * hz / rate;
            sine = std::sin(w0);
            cosine = std::cos(w0);
        }
    };

    static double shelfAlpha(double a, double sine, double slope = kShelfSlope) {
        return sine / 2.0 * std::sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0);
    }

    static BiquadCoefficients normalised(double b0, double b1, double b2, double a0, double a1, double a2) {
        BiquadCoefficients c;
        c.b0 = b0 / a0;
        c.b1 = b1 / a0;
        c.b2 = b2 / a0;
        c.a1 = a1 / a0;
        c.a2 = a2 / a0;
        return c;
    }
};

/**
 * The one or two sections of an equaliser band of [type] (eq::BandType) into [out], and how many. Each type reads only
 * its own settings (FR-024): the gain is the shelves' and the Bell's, the width the Bell's and the Notch's, the slope
 * (eq::Slope) the cuts'. An unknown type gives no section.
 */
inline uint32_t bandSections(uint32_t type, double hz, double gainDb, double q, uint32_t slope, double rate,
                             BiquadCoefficients out[2]) {
    switch (type) {
        case eq::kLowCut:
            if (slope == eq::kDb24) {
                out[0] = BiquadCoefficients::highPass(hz, kCutQ24dB[0], rate);
                out[1] = BiquadCoefficients::highPass(hz, kCutQ24dB[1], rate);
                return 2;
            }
            out[0] = BiquadCoefficients::highPass(hz, kCutQ12dB, rate);
            return 1;
        case eq::kHighCut:
            if (slope == eq::kDb24) {
                out[0] = BiquadCoefficients::lowPass(hz, kCutQ24dB[0], rate);
                out[1] = BiquadCoefficients::lowPass(hz, kCutQ24dB[1], rate);
                return 2;
            }
            out[0] = BiquadCoefficients::lowPass(hz, kCutQ12dB, rate);
            return 1;
        case eq::kLowShelf:
            out[0] = BiquadCoefficients::lowShelf(hz, gainDb, rate);
            return 1;
        case eq::kHighShelf:
            out[0] = BiquadCoefficients::highShelf(hz, gainDb, rate);
            return 1;
        case eq::kBell:
            out[0] = BiquadCoefficients::peaking(hz, gainDb, q, rate);
            return 1;
        case eq::kNotch:
            out[0] = BiquadCoefficients::notch(hz, q, rate);
            return 1;
        default:
            return 0;
    }
}

/** One stereo section: the coefficients, on their way to a target or resting on it, and two states per side. */
class Biquad {
public:
    /** Takes [coefficients] at once; a path in progress ends. The states stay. */
    void set(const BiquadCoefficients& coefficients) {
        now_ = coefficients;
        target_ = coefficients;
        remaining_ = 0;
    }

    /**
     * From the next frame on the coefficients move in a straight line and equal [target] exactly once [frames] frames
     * have been processed; a path in progress is left where it is. No frames means at once.
     */
    void interpolateTo(const BiquadCoefficients& target, uint32_t frames) {
        if (frames == 0) {
            set(target);
            return;
        }
        const double inverse = 1.0 / static_cast<double>(frames);
        target_ = target;
        step_.b0 = (target.b0 - now_.b0) * inverse;
        step_.b1 = (target.b1 - now_.b1) * inverse;
        step_.b2 = (target.b2 - now_.b2) * inverse;
        step_.a1 = (target.a1 - now_.a1) * inverse;
        step_.a2 = (target.a2 - now_.a2) * inverse;
        remaining_ = frames;
    }

    /** Forgets the sound; the coefficients and a path in progress stay. */
    void reset() {
        s1_[0] = s1_[1] = 0.0;
        s2_[0] = s2_[1] = 0.0;
    }

    const BiquadCoefficients& coefficients() const { return now_; }
    const BiquadCoefficients& target() const { return target_; }
    bool interpolating() const { return remaining_ > 0; }

    /** One frame, in place. */
    void processFrame(double& left, double& right) {
        if (remaining_ > 0) advance();
        const double outLeft = now_.b0 * left + s1_[0];
        s1_[0] = now_.b1 * left - now_.a1 * outLeft + s2_[0];
        s2_[0] = now_.b2 * left - now_.a2 * outLeft;
        const double outRight = now_.b0 * right + s1_[1];
        s1_[1] = now_.b1 * right - now_.a1 * outRight + s2_[1];
        s2_[1] = now_.b2 * right - now_.a2 * outRight;
        left = outLeft;
        right = outRight;
    }

    /** [frames] interleaved stereo frames, in place. */
    void process(double* stereo, uint32_t frames) {
        uint32_t i = 0;
        for (; i < frames && remaining_ > 0; ++i) processFrame(stereo[2 * i], stereo[2 * i + 1]);
        if (i == frames) return;
        // Resting on its target: the five numbers and the four states in locals, so that the loop keeps them in registers.
        const double b0 = now_.b0, b1 = now_.b1, b2 = now_.b2, a1 = now_.a1, a2 = now_.a2;
        double s1Left = s1_[0], s2Left = s2_[0], s1Right = s1_[1], s2Right = s2_[1];
        for (; i < frames; ++i) {
            const double left = stereo[2 * i];
            const double right = stereo[2 * i + 1];
            const double outLeft = b0 * left + s1Left;
            s1Left = b1 * left - a1 * outLeft + s2Left;
            s2Left = b2 * left - a2 * outLeft;
            const double outRight = b0 * right + s1Right;
            s1Right = b1 * right - a1 * outRight + s2Right;
            s2Right = b2 * right - a2 * outRight;
            stereo[2 * i] = outLeft;
            stereo[2 * i + 1] = outRight;
        }
        s1_[0] = s1Left;
        s2_[0] = s2Left;
        s1_[1] = s1Right;
        s2_[1] = s2Right;
    }

private:
    /** One step along the path; the last one is the target itself, not a sum that only comes close. */
    void advance() {
        --remaining_;
        if (remaining_ == 0) {
            now_ = target_;
            return;
        }
        now_.b0 += step_.b0;
        now_.b1 += step_.b1;
        now_.b2 += step_.b2;
        now_.a1 += step_.a1;
        now_.a2 += step_.a2;
    }

    BiquadCoefficients now_;
    BiquadCoefficients target_;
    BiquadCoefficients step_;
    uint32_t remaining_ = 0;
    double s1_[2] = {0.0, 0.0};
    double s2_[2] = {0.0, 0.0};
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_BIQUAD_H
