// Four times up and down again for the distortion's shaper (feature 013, T047; contracts/effect-dsp.md "Distortion",
// "Latency"; research R10): a curve with corners makes harmonics above half the rate, which fold back as tones that
// belong to no harmonic of the sound. The shaper therefore runs at four times the rate, between two half-band
// low-pass stages on the way up (x2, x2) and two on the way down, each linear-phase (a symmetric FIR), so that the
// whole round trip is a pure delay and the dry sound can be delayed to meet it.
//
// A half-band filter of 4k+3 taps has its centre at 1/2, zeros at every other tap and k+1 distinct numbers in its
// wings, so each stage is a short polyphase sum: going up, one output is the wings' sum and the other a past input as
// it was; coming down likewise. The taps are a Kaiser-windowed sinc, fixed in units of the rate (they do not depend
// on it) and worked out in the constructor on a host thread.
//
// The round trip of stages with k = a going up and b coming down between the rate and its double, c and d between the
// double and the quadruple, is late by a + b + 1 + (c + d + 1) / 2 frames: a whole number when c + d is odd. Here
// a = 4, b = 4, c = 1, d = 2 (19, 19, 7 and 11 taps): L = 11 frames at any rate, 0.23 ms at 48 kHz and 0.25 ms at
// 44.1 kHz, so FR-052's quarter of a millisecond holds at both. Measured there and back: within 0.2 dB to 16 kHz,
// 0.4 dB down at 18 kHz and 1.9 dB at 20 kHz; on the way down 55 dB under from 32 kHz at the double rate and 50 dB
// under from 72 kHz at the quadruple rate. Longer first stages (23 taps, L = 12) were modelled and bought nothing
// that can be heard: what folds back at four times the rate is the harmonics above 168 kHz, which no filter here can
// reach (a 5 kHz tone through Clip at full Drive: 40 dB under the tone with either).
//
// One channel. Callback-only after construction; no allocation, the state is 80 doubles.
#ifndef TEMBRA_EFFECTS_OVERSAMPLER_H
#define TEMBRA_EFFECTS_OVERSAMPLER_H

#include <cstdint>

namespace tembra::fx {

class Oversampler {
    // k of each stage (4k + 3 taps) and the Kaiser window's beta that shapes it.
    static constexpr uint32_t kUpFirst = 4;
    static constexpr uint32_t kDownFirst = 4;
    static constexpr uint32_t kUpSecond = 1;
    static constexpr uint32_t kDownSecond = 2;
    static constexpr uint32_t kLargestK = 4;
    static constexpr uint32_t kHistory = 16;  // a power of two above 2k + 2 for the largest k
    static constexpr uint32_t kMask = kHistory - 1;

public:
    /** The rate the shaper runs at, in units of the transport's. */
    static constexpr uint32_t kFactor = 4;
    /** L: the frames by which a sound that went up and came straight down again is late. A whole number: 11. */
    static constexpr uint32_t kLatencyFrames = kUpFirst + kDownFirst + 1 + (kUpSecond + kDownSecond + 1) / 2;

    Oversampler();

    /** Forgets the sound: silence in gives silence out from the next frame. */
    void reset();

    /** One frame in, four out at four times the rate. */
    void up(double in, double out[kFactor]) {
        double twice[2];
        upFirst_.process(in, twice);
        upSecond_.process(twice[0], out);
        upSecond_.process(twice[1], out + 2);
    }

    /** Four frames at four times the rate in, one out. */
    double down(const double in[kFactor]) {
        const double first = downSecond_.process(in[0], in[1]);
        const double second = downSecond_.process(in[2], in[3]);
        return downFirst_.process(first, second);
    }

private:
    /** The k + 1 distinct wing taps of a half-band low-pass of 4k + 3 taps, outermost first; the centre tap is 1/2. */
    struct HalfBand {
        uint32_t k = 0;
        double wing[kLargestK + 1] = {};
        /** A sinc at a quarter of the rate under a Kaiser window of [beta], its wings scaled to add up to 1/2. */
        void design(uint32_t order, double beta);
    };

    /** To twice the rate: per input the wings' sum (times 2, for the zeros between the inputs) and an input as it was. */
    struct Up {
        HalfBand taps;
        double history[kHistory] = {};
        uint32_t at = 0;
        void process(double in, double out[2]) {
            const uint32_t k = taps.k;
            history[at & kMask] = in;
            double sum = 0.0;
            for (uint32_t q = 0; q <= k; ++q) {
                sum += taps.wing[q] * (history[(at - q) & kMask] + history[(at - (2 * k + 1 - q)) & kMask]);
            }
            out[0] = 2.0 * sum;
            out[1] = history[(at - k) & kMask];
            ++at;
        }
        void reset();
    };

    /** To half the rate: per pair of inputs the wings' sum over the first ones and half of a second one as it was. */
    struct Down {
        HalfBand taps;
        double even[kHistory] = {};
        double odd[kHistory] = {};
        uint32_t at = 0;
        double process(double first, double second) {
            const uint32_t k = taps.k;
            even[at & kMask] = first;
            odd[at & kMask] = second;
            double sum = 0.5 * odd[(at - k - 1) & kMask];
            for (uint32_t q = 0; q <= k; ++q) {
                sum += taps.wing[q] * (even[(at - q) & kMask] + even[(at - (2 * k + 1 - q)) & kMask]);
            }
            ++at;
            return sum;
        }
        void reset();
    };

    static_assert((kUpSecond + kDownSecond) % 2 == 1, "c + d must be odd for the round trip to be whole frames");
    static_assert(kLatencyFrames <= 12, "FR-052: at most 12 frames at 48 kHz");
    static_assert(2 * kLargestK + 2 <= kHistory, "the history holds the longest stage's wings");

    Up upFirst_;
    Up upSecond_;
    Down downSecond_;
    Down downFirst_;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_OVERSAMPLER_H
